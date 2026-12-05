package com.dawnlight.smartalarm.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text

/** Standard scrolling screen with an optional edge button. */
@Composable
fun ListScreen(
    edgeIcon: Int? = null,
    edgeLabel: String? = null,
    onEdge: (() -> Unit)? = null,
    content: TransformingLazyColumnScope.() -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    if (onEdge != null) {
        ScreenScaffold(
            scrollState = state,
            edgeButton = {
                EdgeButton(onClick = onEdge) {
                    if (edgeIcon != null) Icon(painterResource(edgeIcon), contentDescription = edgeLabel, modifier = Modifier.size(24.dp))
                    else Text(edgeLabel.orEmpty())
                }
            },
        ) { padding -> TransformingLazyColumn(state = state, contentPadding = padding, content = content) }
    } else {
        ScreenScaffold(scrollState = state) { padding ->
            TransformingLazyColumn(state = state, contentPadding = padding, content = content)
        }
    }
}

@Composable
fun Header(text: String) {
    ListHeader { Text(text, textAlign = TextAlign.Center) }
}

@Composable
fun BodyText(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = color,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
fun ButtonIcon(@DrawableRes id: Int, tint: Color = Color.Unspecified) {
    Box(contentAlignment = Alignment.Center) {
        Icon(
            painter = painterResource(id),
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = if (tint == Color.Unspecified) MaterialTheme.colorScheme.primary else tint,
        )
    }
}

val NoPadding = PaddingValues(0.dp)
