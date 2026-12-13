package com.cutedog.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun PawMark(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val ink = colors.primary
    val glaze = Brush.linearGradient(listOf(colors.surface, colors.secondaryContainer))
    Canvas(modifier.shadow(3.dp, CircleShape, ambientColor = ink, spotColor = ink)
        .background(glaze, CircleShape)
        .border(1.dp, Color.White.copy(alpha = .36f), CircleShape).padding(7.dp)) {
        val w = size.width
        val h = size.height
        drawOval(ink, Offset(.24f * w, .51f * h), Size(.54f * w, .38f * h))
        drawOval(ink, Offset(.04f * w, .35f * h), Size(.18f * w, .25f * h))
        drawOval(ink, Offset(.25f * w, .13f * h), Size(.20f * w, .31f * h))
        drawOval(ink, Offset(.53f * w, .12f * h), Size(.20f * w, .31f * h))
        drawOval(ink, Offset(.78f * w, .34f * h), Size(.18f * w, .25f * h))
    }
}

@Composable
internal fun ChatBubble(
    speaker: String, text: String, user: Boolean, modifier: Modifier = Modifier,
    onDelete: (() -> Unit)? = null, deleteTag: String = "",
) {
    val colors = MaterialTheme.colorScheme
    val bubble = RoundedCornerShape(topStart = if (user) 21.dp else 5.dp, topEnd = if (user) 5.dp else 21.dp,
        bottomStart = 21.dp, bottomEnd = 21.dp)
    val fill = if (user) colors.primary else colors.surface
    val glaze = Brush.linearGradient(listOf(
        lerp(fill, Color.White, if (user) .07f else .03f),
        fill,
        lerp(fill, colors.onSurface, if (user) .07f else .022f)
    ))
    Column(modifier.fillMaxWidth().padding(start = if (user) 28.dp else 0.dp, end = if (user) 0.dp else 28.dp),
        horizontalAlignment = if (user) Alignment.End else Alignment.Start) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!user) PawMark(Modifier.size(31.dp))
            Text(speaker, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f, fill = false))
            if (onDelete != null) {
                Box {
                    var menu by remember { mutableStateOf(false) }
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp).testTag(deleteTag)
                        .semantics { contentDescription = "这条消息的操作" }) {
                        Text("···", style = MaterialTheme.typography.titleMedium, color = colors.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("删除消息") }, onClick = { menu = false; onDelete() })
                    }
                }
            }
        }
        Surface(
            shape = bubble,
            color = Color.Transparent,
            contentColor = if (user) colors.onPrimary else colors.onSurface,
            modifier = Modifier.widthIn(max = 520.dp)
                .shadow(5.dp, bubble, ambientColor = colors.primary, spotColor = colors.primary)
                .background(glaze, bubble)
                .border(1.dp, Color.White.copy(alpha = if (user) .15f else .42f), bubble),
        ) {
            SelectionContainer { Text(text, Modifier.padding(horizontal = 17.dp, vertical = 11.dp),
                style = MaterialTheme.typography.bodyLarge) }
        }
    }
}
