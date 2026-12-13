package com.cutedog.app.pet.animation

/** Small immutable reference; contains no pixels and is cheap to allocate. */
data class ClipFrame(val clipId: String, val index: Int, val path: String)
data class TravelReservation(val heading: Int, val fraction: Double)
data class ClipAdvancePlan(val from: ClipFrame, val next: ClipFrame, val revision: Long, val phaseBridge: String? = null)

/** Main-thread control only. Never skips authored intermediate poses or advances a missing frame. */
class ClipDirector(val manifest: ClipManifest) {
    var clipId: String = manifest.initialClip; private set
    var frameIndex: Int = 0; private set
    var requestedClip: String = manifest.initialClip; private set
    var requestedHeading: ClipHeading? = manifest.clips.getValue(manifest.initialClip).heading
        ?: manifest.clips["stand"]?.heading; private set
    private val route = java.util.ArrayDeque<String>()
    private var revision = 0L
    private var settlingTouch = false

    /** While a second tap is still possible, ease only the idle pose back to its own
     * neutral seam. Never request a gesture, move, or displace a pending interaction. */
    internal fun prepareTouch() {
        if (route.isNotEmpty() || hasReservedTravelSequence || clipId !in neutralHolds) return
        requestedClip = clipId
        settlingTouch = true
        revision++
    }

    internal fun finishPreparation() {
        if (settlingTouch) { settlingTouch = false; revision++ }
    }

    // A phase exit can return to stand:0 even when the requested gesture has no
    // certified zero-velocity entry of its own. Only shorten a real stationary
    // hold at that seam. An isolated matching frame mid-cycle is not a hold.
    private data class NeutralHold(val firstMoving: Int, val lastMoving: Int)
    private val neutralHolds = buildMap {
        for (clip in manifest.clips.values) {
            val exits = manifest.phaseExits(clip.id)
            // Manifest validation guarantees a loop with zero travel and a fixed heading.
            if (exits.isEmpty() || clip.entryStateSha256 == null || clip.entryStateSha256 != clip.exitStateSha256) continue
            val frames = clip.frameSha256
            val neutral = frames.first()
            if (frames[1] != neutral || frames.last() != neutral) continue
            if (exits.any { it.terminalProof?.sha256 != neutral || it.exitStateSha256 != clip.entryStateSha256 }) continue
            put(clip.id, NeutralHold(frames.indexOfFirst { it != neutral }, frames.indexOfLast { it != neutral }))
        }
    }

    private fun atNeutralHold(clip: FrameClip, index: Int, target: String): Boolean {
        val hold = neutralHolds[clip.id] ?: return false
        if (index in hold.firstMoving..hold.lastMoving) return false
        val next = manifest.clips.getValue(target)
        return clip.frameSha256[index] == next.frameSha256.first() &&
            (next.entryStateSha256 == null || next.entryStateSha256 == clip.exitStateSha256)
    }

    var rejectedTravelTarget: String? = null; private set
    /** Includes an already-entered zero-travel startup; it is not permission for a new route. */
    var hasReservedTravelSequence: Boolean = false; private set
    val current: ClipFrame get() = ref(clipId, frameIndex)
    val queuedClips: List<String> get() = route.toList()
    val canonicalClipId: String get() = manifest.canonicalClipId(clipId)!!
    /** A user-facing gesture still ahead on this route, excluding its automatic return trip. */
    val approachingInteraction: Boolean get() {
        if (route.peekLast() != requestedClip || clipId == requestedClip) return false
        val target = manifest.clips.getValue(requestedClip)
        val name = target.variantOf ?: target.id
        return name in TOUCH_RESPONSES && !target.travelEnabled &&
            (!target.loop || name == "tail_wag") && target.entryPose == target.exitPose
    }
    /** A bridge never reports its destination heading before its genuine final pose is reached. */
    val travelHeading: Int get() = manifest.clips.getValue(clipId).let { clip ->
        if (manifest.travelReady(clip.id) && clip.heading == clip.exitHeading)
            (clip.heading?.sign ?: 0) * (if (clip.backwardTravel) -1 else 1) else 0
    }
    val canTravel: Boolean get() = travelHeading != 0
    val stoppingTravelFraction: Double? get() = manifest.stoppingTravelFraction(clipId, frameIndex)
    val maximumStepFraction: Double get() = manifest.clips.getValue(clipId).projectedTravel.maxOrNull() ?: 0.0
    val canInterrupt: Boolean get() = manifest.clips.getValue(clipId).let {
        frameIndex == it.frames.lastIndex || (it.interrupt == ClipInterrupt.IMMEDIATE && frameIndex in it.safeExitFrames) ||
            (route.isNotEmpty() && atNeutralHold(it, frameIndex, route.first))
    }

    fun request(target: String): Boolean {
        val name = manifest.requestableName(target) ?: return false
        val actual = manifest.resolveClip(name, requestedHeading) ?: return false
        val path = manifest.route(clipId, actual) ?: return false
        finishPreparation()
        route.clear(); route.addAll(path); requestedClip = actual
        revision++
        // Exact variant requests also carry an explicit direction; ordinary interactions retain
        // the next desired travel direction while the graph returns to their authored front pose.
        manifest.clips.getValue(name).takeIf { it.variantOf != null }?.heading?.let { requestedHeading = it }
        releaseCancelledStaticReservation()
        return true
    }

    /** Replans the same canonical motion through real stop/turn/start clips, without mirroring. */
    fun requestHeading(sign: Int): Boolean {
        val heading = ClipHeading.fromSign(sign) ?: return false
        val idle = manifest.headingIdle(heading) ?: return false
        if (requestedHeading == heading) return true // A repeated host hint must not overwrite an interaction.
        val canonical = manifest.canonicalClipId(requestedClip)!!
        val actual = manifest.resolveClip(canonical, heading)?.takeIf { manifest.clips.getValue(it).heading == heading } ?: idle
        val path = manifest.route(clipId, actual) ?: return false
        finishPreparation()
        route.clear(); route.addAll(path); requestedClip = actual; requestedHeading = heading
        revision++
        releaseCancelledStaticReservation()
        return true
    }

    fun requestStop(): Boolean {
        finishPreparation()
        if (isSafeStandingClip()) hasReservedTravelSequence = false
        val heading = manifest.clips.getValue(clipId).exitHeading
        if (heading == null) {
            // Legacy stationary poses (for example back_stand/turn_back) may have no heading.
            // Follow only nonmoving authored clips to a stand; never freeze a valid zero-travel return.
            val fallback = stationaryReturn() ?: return false
            route.clear(); route.addAll(fallback.second); requestedClip = fallback.first
            revision++
            requestedHeading = manifest.clips.getValue(fallback.first).heading ?: requestedHeading
            releaseCancelledStaticReservation()
            return true
        }
        val idle = manifest.headingIdle(heading) ?: return false
        val path = manifest.route(clipId, idle) ?: return false
        route.clear(); route.addAll(path); requestedClip = idle; requestedHeading = heading
        revision++
        releaseCancelledStaticReservation()
        return true
    }

    private fun releaseCancelledStaticReservation() {
        if (!hasReservedTravelSequence || manifest.travelReady(requestedClip)) return
        val heading = manifest.clips.getValue(clipId).exitHeading ?: return
        val idle = manifest.headingIdle(heading) ?: return
        val home = manifest.route(clipId, idle) ?: return
        // A stationary phase bridge can safely finish without starting the cancelled walk.
        // A zero-travel walk_start whose return requires walk/stop must keep its reservation.
        if ((listOf(clipId) + home).all { id -> manifest.clips.getValue(id).let {
                !it.travelEnabled && it.projectedTravel.size == it.frames.size && it.projectedTravel.all { distance -> distance == 0.0 }
            } }) hasReservedTravelSequence = false
    }

    private fun stationaryReturn(): Pair<String, List<String>>? {
        fun stationary(id: String) = manifest.clips.getValue(id).let {
            !it.travelEnabled && it.projectedTravel.none { value -> value > 0.0 }
        }
        if (!stationary(clipId)) return null
        val queue = java.util.ArrayDeque<String>(); queue.add(clipId)
        val previous = mutableMapOf<String, String?>(clipId to null)
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            val clip = manifest.clips.getValue(id)
            if (clip.loop && manifest.canonicalClipId(id) == "stand") {
                val path = mutableListOf<String>(); var cursor = id
                while (cursor != clipId) { path += cursor; cursor = previous.getValue(cursor)!! }
                return id to path.asReversed()
            }
            for (next in clip.transitions) if (next !in previous && stationary(next)) {
                previous[next] = id; queue.add(next)
            }
        }
        return null
    }

    private fun returnIdle(): String = manifest.clips.getValue(clipId).exitHeading
        ?.let(manifest::headingIdle) ?: manifest.initialClip

    /** Signed, resolution-independent authored travel, consumed only with this exact ready frame. */
    fun projectedTravelFor(next: ClipFrame): Double {
        require(next == peekNext()) { "位移必须与即将提交的真实帧对应" }
        if (!canTravel) return 0.0
        return manifest.clips.getValue(clipId).projectedTravel[frameIndex] * travelHeading
    }
    /** Look beyond stationary startup/turn bridges before leaving a safe standing pose. */
    fun travelReservationFor(next: ClipFrame): TravelReservation? {
        require(next == peekNext())
        return travelReservationFor(ClipAdvancePlan(current, next, revision))
    }
    fun travelReservationFor(plan: ClipAdvancePlan): TravelReservation? {
        validate(plan)
        val next = plan.next
        val repeatsCycle = next.clipId == clipId && next.index == 0 && frameIndex == manifest.clips.getValue(clipId).frames.lastIndex
        if (next.clipId == clipId && !repeatsCycle) return null
        val continuation = if (plan.phaseBridge != null) listOf(plan.phaseBridge) + manifest.route(plan.phaseBridge, requestedClip).orEmpty()
            else if (repeatsCycle) listOf(clipId)
            else if (route.firstOrNull() == next.clipId) route.toList()
            else manifest.route(clipId, returnIdle()).orEmpty()
        val firstMoving = continuation.firstOrNull { manifest.travelReady(it) } ?: return null
        val fraction = manifest.stoppingTravelFraction(firstMoving, 0) ?: return null
        val moving = manifest.clips.getValue(firstMoving)
        val heading = moving.heading!!.sign * (if (moving.backwardTravel) -1 else 1)
        // The current inclusive interval may still move on the boundary before the new clip.
        // Adding its magnitude is conservative even when a later turn changes direction.
        return TravelReservation(heading, fraction + kotlin.math.abs(if (plan.phaseBridge != null) 0.0 else projectedTravelFor(next)))
    }
    fun commitIfTravelAllowed(next: ClipFrame, approve: (Double) -> Boolean): Double? =
        commitIfTravelAllowed(next, approve, { _, _ -> true })

    fun commitIfTravelAllowed(next: ClipFrame, approve: (Double) -> Boolean, approveEntry: (Int, Double) -> Boolean): Double? {
        require(next == peekNext())
        return commitIfTravelAllowed(ClipAdvancePlan(current, next, revision), approve, approveEntry)
    }
    fun commitIfTravelAllowed(plan: ClipAdvancePlan, approve: (Double) -> Boolean, approveEntry: (Int, Double) -> Boolean): Double? {
        validate(plan)
        rejectedTravelTarget = null
        val travel = if (plan.phaseBridge != null) 0.0 else projectedTravelFor(plan.next)
        val reservation = travelReservationFor(plan)
        if (reservation != null && !approveEntry(reservation.heading, reservation.fraction)) {
            rejectedTravelTarget = manifest.canonicalClipId(requestedClip)
            requestStop() // Retain this real pose and route safely back, never enter a dead-end gait.
            return null
        }
        if (travel != 0.0 && !approve(travel)) return null
        commit(plan)
        if (reservation != null && !isSafeStandingClip()) hasReservedTravelSequence = true
        return travel
    }

    /** The currently displayed anchor is already past; only a strictly future source interval may branch. */
    fun upcomingPhaseBridge(): FrameClip? {
        if ((!settlingTouch && route.isEmpty()) || canInterrupt) return null
        val source = manifest.clips.getValue(clipId)
        val exits = manifest.phaseExits(clipId)
        if (exits.isEmpty()) return null
        val ordinaryTime = (source.frames.size - frameIndex).toDouble() / source.fps + routeTimeBeforeGoal(route.toList())
        return exits.firstOrNull { bridge ->
            val anchor = bridge.phaseEntry!!.atFrame
            if (anchor <= frameIndex) return@firstOrNull false
            val after = manifest.route(bridge.id, requestedClip)
            after != null &&
                (anchor - frameIndex).toDouble() / source.fps + bridge.frames.size.toDouble() / bridge.fps + routeTimeBeforeGoal(after) < ordinaryTime - 1e-9
        }
    }

    private fun routeTimeBeforeGoal(path: List<String>): Double = (0 until path.lastIndex).sumOf { i ->
        val part = manifest.clips.getValue(path[i])
        // Count the actual neutral entry interval. The bridge still finishes every frame,
        // and the next gesture is only reached through the existing stand -> gesture edge.
        val intervals = if (atNeutralHold(part, 0, path[i + 1])) 1 else part.frames.size
        intervals.toDouble() / part.fps
    }

    /** Readiness is a cache-only query. A late bridge never displaces a later, different source phase. */
    fun planNext(isReady: (String) -> Boolean): ClipAdvancePlan {
        val bridge = upcomingPhaseBridge()?.takeIf { it.phaseEntry!!.atFrame == frameIndex + 1 && it.frames.take(2).all(isReady) }
        return if (bridge == null) ClipAdvancePlan(current, peekNext(), revision)
            else ClipAdvancePlan(current, ref(bridge.id, 0), revision, bridge.id)
    }

    private fun validate(plan: ClipAdvancePlan) {
        require(plan.revision == revision && plan.from == current) { "过期帧计划不能提交" }
        if (plan.phaseBridge == null) require(plan.next == peekNext()) { "普通帧计划不符" }
        else {
            val bridge = upcomingPhaseBridge()
            require(bridge != null && bridge.id == plan.phaseBridge && bridge.phaseEntry!!.atFrame == frameIndex + 1 && plan.next == ref(bridge.id, 0)) { "相位桥与当前真实入口不符" }
        }
    }

    fun commit(plan: ClipAdvancePlan) {
        validate(plan)
        if (plan.phaseBridge == null) { commit(plan.next); return }
        val after = requireNotNull(manifest.route(plan.phaseBridge, requestedClip))
        settlingTouch = false
        route.clear(); route.addAll(after)
        clipId = plan.phaseBridge; frameIndex = 0; revision++
    }

    fun peekNext(): ClipFrame {
        val clip = manifest.clips.getValue(clipId)
        if (route.isNotEmpty() && canInterrupt) return ref(route.first, 0)
        if (frameIndex < clip.frames.lastIndex) return ref(clipId, frameIndex + 1)
        if (clip.loop) return ref(clipId, 0)
        val home = manifest.route(clipId, returnIdle()) ?: return current
        return home.firstOrNull()?.let { ref(it, 0) } ?: current
    }

    /** Caller commits only after the exact frame is decoded; slow I/O pauses rather than invents frames. */
    fun commit(next: ClipFrame) {
        require(next == peekNext()) { "不能跳过动作帧或绕过姿态转移" }
        if (next.index == 0) settlingTouch = false
        if (next.clipId != clipId) {
            if (route.firstOrNull() == next.clipId) route.removeFirst()
            else { // One-shot completed without a new request: retain the entire authored return route.
                route.clear()
                route.addAll(manifest.route(clipId, returnIdle()).orEmpty().drop(1))
            }
        }
        clipId = next.clipId; frameIndex = next.index
        revision++
        if (isSafeStandingClip()) hasReservedTravelSequence = false
    }

    private fun isSafeStandingClip(): Boolean = manifest.clips.getValue(clipId).heading?.let {
        manifest.headingIdle(it) == clipId
    } == true

    /** Prioritized lookahead without mutating playback. Includes the next clip's first frames. */
    fun prefetchPaths(lookAhead: Int = 8): List<String> {
        val clip = manifest.clips.getValue(clipId)
        val next = peekNext()
        val result = linkedSetOf(current.path, next.path)
        // Protect the next genuine source frame plus the nearest bridge entry/next sample before
        // lower-priority lookahead; even the six-frame pressure budget can make this choice.
        upcomingPhaseBridge()?.let { result.addAll(it.frames.take(2)) }
        for (step in 1..lookAhead) {
            if (next.clipId != clipId) break
            val index = frameIndex + step
            if (index <= clip.frames.lastIndex) result += clip.frames[index]
            else if (clip.loop && route.isEmpty()) result += clip.frames[index % clip.frames.size]
        }
        val nextClip = route.firstOrNull() ?: if (!clip.loop) manifest.route(clipId, returnIdle())?.firstOrNull() else null
        nextClip?.let {
            val part = manifest.clips.getValue(it)
            val following = route.elementAtOrNull(1)
            if (following != null && atNeutralHold(part, 0, following)) {
                result += part.frames.first()
                result.addAll(manifest.clips.getValue(following).frames.take(3))
            } else result.addAll(part.frames.take(3))
        }
        // Warm just the next reachable anchor during idle, behind normal playback.
        // If memory is tight these speculative frames are the first to drop.
        if (route.isEmpty()) manifest.phaseExits(clipId).firstOrNull {
            it.phaseEntry!!.atFrame - frameIndex in 1..lookAhead
        }?.let { result.addAll(it.frames.take(2)) }
        return result.toList()
    }
    private fun ref(id: String, frame: Int) = ClipFrame(id, frame, manifest.clips.getValue(id).frames[frame])

    private companion object {
        val TOUCH_RESPONSES = setOf("pet_head", "nuzzle", "tilt", "wave", "lick_paw", "stretch",
            "cuddle", "belly_up", "relax", "soothe", "happy", "tail_wag")
    }
}
