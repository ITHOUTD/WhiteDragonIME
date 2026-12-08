package com.whale.ime.ui.deepseek

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun DeepSeekDocumentPicker(modifier: Modifier, onSelect: (DeepSeekDocumentEntry) -> Unit) {
    val context = LocalContext.current
    val documents = remember(context) { DeepSeekDocuments(context.applicationContext) }
    var path by remember(documents) { mutableStateOf(emptyList<DeepSeekDocumentEntry>()) }
    val parent = path.lastOrNull()
    val content by produceState<DocumentListing>(DocumentListing.Message("正在读取文件…"), documents, parent) {
        value = DocumentListing.Message("正在读取文件…")
        value = withContext(Dispatchers.IO) {
            val tree = documents.tree
            val allFiles = documents.allFilesGranted
            if (!allFiles && tree == null) {
                DocumentListing.Message("请先到应用首页「DeepSeek 设置」开启所有文件访问。")
            } else {
                runCatching {
                    if (allFiles) documents.sharedStorageChildren(parent?.uri)
                    else documents.children(checkNotNull(tree), parent?.uri)
                }.fold(
                    onSuccess = { entries ->
                        if (entries.isEmpty()) DocumentListing.Message("这个文件夹没有可选的文件。")
                        else DocumentListing.Entries(entries)
                    },
                    onFailure = { DocumentListing.Message("无法读取目录，请检查文件访问权限。") },
                )
            }
        }
    }
    Column(modifier.fillMaxWidth()) {
        if (parent != null) PanelAction("上一级 · ${parent.name}") { path = path.dropLast(1) }
        when (val listing = content) {
            is DocumentListing.Message -> Box(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(listing.text, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            is DocumentListing.Entries -> LazyColumn(Modifier.weight(1f)) {
                items(listing.items, key = { it.uri.toString() }) { entry ->
                    Text(
                        if (entry.directory) "${entry.name}  ›" else entry.name,
                        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) {
                            if (entry.directory) path = path + entry else onSelect(entry)
                        }.padding(horizontal = 16.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private sealed interface DocumentListing {
    data class Message(val text: String) : DocumentListing
    data class Entries(val items: List<DeepSeekDocumentEntry>) : DocumentListing
}
