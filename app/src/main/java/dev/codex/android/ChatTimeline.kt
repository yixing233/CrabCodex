package dev.codex.android

import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun ChatTimeline(
    items: List<ChatItem>,
    modifier: Modifier = Modifier,
    showLatestButton: Boolean = true,
    followInitially: Boolean = true,
) {
    val groups = remember(items) {
        buildList<List<ChatItem>> {
            var activity = mutableListOf<ChatItem>()
            items.forEach { item ->
                if (isActivity(item)) activity.add(item)
                else {
                    if (activity.isNotEmpty()) { add(activity.toList()); activity = mutableListOf() }
                    add(listOf(item))
                }
            }
            if (activity.isNotEmpty()) add(activity.toList())
        }
    }
    val list = rememberLazyListState()
    val dragging by list.interactionSource.collectIsDraggedAsState()
    var following by rememberSaveable { mutableStateOf(followInitially) }
    var lastHeight by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(dragging) { if (dragging) following = false }
    LaunchedEffect(groups.size, items.lastOrNull()?.id, lastHeight) {
        if (following && !dragging && groups.isNotEmpty()) list.scrollToItem(groups.lastIndex, lastHeight)
    }
    Box(modifier.fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize().testTag("messages"), state = list,
            contentPadding = PaddingValues(horizontal = AppLayout.gutter, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(AppLayout.timelineGap)) {
            items(groups, key = { it.first().id }) { group ->
                Box(Modifier.testTag("message-${group.first().id}").then(
                    if (group.last().id == items.lastOrNull()?.id) Modifier.onSizeChanged { lastHeight = it.height } else Modifier
                )) { if (isActivity(group.first())) ActivityGroup(group) else ChatMessage(group.single()) }
            }
        }
        if (!following && showLatestButton && items.isNotEmpty()) FilledTonalButton(onClick = {
            scope.launch { list.scrollToItem(groups.lastIndex, lastHeight); following = true }
        }, modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            LucideIcon(R.drawable.lucide_chevron_down, size = 16.dp)
            Spacer(Modifier.width(6.dp))
            Text("最新回复", fontSize = 14.sp)
        }
    }
}
