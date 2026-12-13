package com.alicia.cloudstorage.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alicia.cloudstorage.phone.data.StorageNode
import com.alicia.cloudstorage.phone.data.StorageNodeType

internal fun selectedShareBytes(
    items: List<StorageNode>,
    selectedNodeIds: Set<Long>,
): Long {
    val children = items.groupBy { it.parentId }
    val selectedRootIds = ShareTreeSelection.minimalSelectedRootIds(items, selectedNodeIds).toSet()

    fun nodeBytes(node: StorageNode): Long =
        if (node.type == StorageNodeType.FILE) {
            node.size
        } else {
            children[node.id].orEmpty().sumOf(::nodeBytes)
        }

    return items
        .filter { it.id in selectedRootIds }
        .sumOf(::nodeBytes)
}

@Composable
internal fun ShareNodeTree(
    items: List<StorageNode>,
    rootNodeIds: List<Long>,
    expandedFolderIds: Set<Long>,
    selectedNodeIds: Set<Long>,
    allowSave: Boolean,
    baseUrl: String,
    authToken: String,
    onToggleFolder: (Long) -> Unit,
    onToggleNode: (Long) -> Unit,
) {
    val byId = remember(items) { items.associateBy { it.id } }
    val children = remember(items) { items.groupBy { it.parentId } }
    val roots = remember(items, rootNodeIds) {
        rootNodeIds.mapNotNull { byId[it] }.ifEmpty { items.filter { it.parentId == null } }
    }

    if (roots.isEmpty()) {
        EmptyCard("分享内容为空")
    } else {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .addCardChrome(RoundedCornerShape(18.dp)),
            color = Color.White,
            shape = RoundedCornerShape(18.dp),
        ) {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
            roots.forEach { node ->
                ShareNodeRow(
                    node = node,
                    level = 0,
                    children = children,
                    expandedFolderIds = expandedFolderIds,
                    selectedNodeIds = selectedNodeIds,
                    allowSave = allowSave,
                    baseUrl = baseUrl,
                    authToken = authToken,
                    onToggleFolder = onToggleFolder,
                    onToggleNode = onToggleNode,
                )
            }
            }
        }
    }
}

@Composable
private fun ShareNodeRow(
    node: StorageNode,
    level: Int,
    children: Map<Long?, List<StorageNode>>,
    expandedFolderIds: Set<Long>,
    selectedNodeIds: Set<Long>,
    allowSave: Boolean,
    baseUrl: String,
    authToken: String,
    onToggleFolder: (Long) -> Unit,
    onToggleNode: (Long) -> Unit,
) {
    val isFolder = node.type == StorageNodeType.FOLDER
    val expanded = node.id in expandedFolderIds
    val selected = node.id in selectedNodeIds
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (selected) Color(0xFFF7FBFF) else Color.Transparent)
                .noRippleClickable {
                    if (isFolder) {
                        onToggleFolder(node.id)
                    } else if (allowSave) {
                        onToggleNode(node.id)
                    }
                }
                .padding(start = (10 + level * 18).dp, top = 10.dp, end = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NodeThumbnailBox(
                node = node,
                baseUrl = baseUrl,
                authToken = authToken,
                modifier = Modifier.size(52.dp),
                shape = RoundedCornerShape(13.dp),
                backgroundColor = Color.Transparent,
                fallbackIconScale = 1.45f,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(node.name, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (isFolder) "文件夹" else formatBytes(node.size), color = Muted, fontSize = 12.sp)
            }
            if (isFolder) {
                Text(if (expanded) "收起" else "展开", color = PrimaryBlueDeep, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            if (allowSave) {
                SelectionCircle(
                    selected = selected,
                    onClick = { onToggleNode(node.id) },
                    size = 22.dp,
                )
            }
        }
        if (isFolder && expanded) {
            children[node.id].orEmpty().forEach { child ->
                ShareNodeRow(
                    node = child,
                    level = level + 1,
                    children = children,
                    expandedFolderIds = expandedFolderIds,
                    selectedNodeIds = selectedNodeIds,
                    allowSave = allowSave,
                    baseUrl = baseUrl,
                    authToken = authToken,
                    onToggleFolder = onToggleFolder,
                    onToggleNode = onToggleNode,
                )
            }
        }
    }
}
