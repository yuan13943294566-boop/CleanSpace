package com.cleanspace.app

import android.content.ContentUris
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.util.Locale

data class LargeFile(val name: String, val size: Long, val uri: android.net.Uri, val mime: String?)
class MainActivity : ComponentActivity() {
    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { CleanSpaceScreen(
            onChooseFolder = { folderPicker.launch(null) },
            onScan = { scanLargeFiles() },
            onDelete = { files -> deleteFiles(files) },
            total = Environment.getDataDirectory().totalSpace,
            free = Environment.getDataDirectory().freeSpace
        ) }
    }
    private suspend fun scanLargeFiles(): List<LargeFile> = withContext(Dispatchers.IO) {
        val out = mutableListOf<LargeFile>()
        val collection = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.MIME_TYPE)
        val selection = "${MediaStore.Files.FileColumns.SIZE} >= ?"
        contentResolver.query(collection, projection, selection, arrayOf((50L*1024*1024).toString()), "${MediaStore.Files.FileColumns.SIZE} DESC")?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val name = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val size = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            val mime = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
            while (c.moveToNext()) {
                val fileId = c.getLong(id)
                out += LargeFile(c.getString(name) ?: "未命名文件", c.getLong(size), ContentUris.withAppendedId(collection, fileId), c.getString(mime))
            }
        }
        out
    }
    private fun deleteFiles(files: List<LargeFile>) {
        if (Build.VERSION.SDK_INT >= 30) {
            val request = MediaStore.createDeleteRequest(contentResolver, files.map { it.uri })
            @Suppress("DEPRECATION")
            startIntentSenderForResult(request.intentSender, 900, null, 0, 0, 0)
        } else files.forEach { runCatching { contentResolver.delete(it.uri, null, null) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CleanSpaceScreen(onChooseFolder: () -> Unit, onScan: suspend () -> List<LargeFile>, onDelete: (List<LargeFile>) -> Unit, total: Long, free: Long) {
    var files by remember { mutableStateOf<List<LargeFile>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val used = (total - free).coerceAtLeast(0)
    val percent = if (total > 0) used.toFloat() / total else 0f
    val scope = rememberCoroutineScope()
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF246BFD), background = Color(0xFFF5F7FB), surface = Color.White)) {
        Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
            TopAppBar(title = { Text("CleanSpace", style = MaterialTheme.typography.titleLarge) }, actions = { Text("净空间", modifier = Modifier.padding(end = 18.dp), color = MaterialTheme.colorScheme.primary) })
        }) { pad ->
            LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item {
                    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF102B58))) {
                        Column(Modifier.fillMaxWidth().padding(22.dp)) {
                            Text("手机存储概览", color = Color.White.copy(alpha=.75f))
                            Spacer(Modifier.height(12.dp))
                            Text("${(percent*100).toInt()}%", color = Color.White, style = MaterialTheme.typography.displayLarge)
                            LinearProgressIndicator(progress = { percent.coerceIn(0f,1f) }, modifier = Modifier.fillMaxWidth().padding(vertical=12.dp), color=Color(0xFF8EE6D0), trackColor=Color.White.copy(alpha=.2f))
                            Text("已用 ${formatSize(used)}     可用 ${formatSize(free)}", color=Color.White)
                        }
                    }
                }
                item { Text("空间整理", style=MaterialTheme.typography.titleMedium) }
                item {
                    Card {
                        Column(Modifier.padding(18.dp), verticalArrangement=Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically) { Icon(Icons.Rounded.FolderOpen, null, tint=MaterialTheme.colorScheme.primary); Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)) { Text("授权整理文件夹", style=MaterialTheme.typography.titleMedium); Text("选择你希望 CleanSpace 检查的目录", style=MaterialTheme.typography.bodySmall, color=Color.Gray) }; TextButton(onClick=onChooseFolder){Text("选择")} }
                            HorizontalDivider()
                            Row(verticalAlignment=Alignment.CenterVertically) { Icon(Icons.Rounded.Storage, null, tint=MaterialTheme.colorScheme.primary); Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)){Text("大文件扫描");Text("查找大于 50 MB 的媒体和共享文件", style=MaterialTheme.typography.bodySmall, color=Color.Gray)}; Button(enabled=!scanning,onClick={ scanning=true; kotlinx.coroutines.MainScope().launch { files=onScan(); selected=emptySet(); scanning=false } }) { Text(if(scanning) "扫描中" else "开始扫描") } }
                        }
                    }
                }
                if (files.isNotEmpty()) item { Row(verticalAlignment=Alignment.CenterVertically){Text("扫描结果（${files.size}）", style=MaterialTheme.typography.titleMedium); Spacer(Modifier.weight(1f)); TextButton(onClick={selected=files.map{it.uri.toString()}.toSet()}){Text("全选")} } }
                items(files, key={it.uri.toString()}) { file ->
                    Card { Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment=Alignment.CenterVertically) {
                        Checkbox(checked=file.uri.toString() in selected,onCheckedChange={v->selected=if(v) selected+file.uri.toString() else selected-file.uri.toString()})
                        Column(Modifier.weight(1f)){Text(file.name, maxLines=1);Text("${formatSize(file.size)} · ${file.mime ?: "未知类型"}",style=MaterialTheme.typography.bodySmall,color=Color.Gray)}
                    } }
                }
                if(selected.isNotEmpty()) item { Button(onClick={confirmDelete=true}, modifier=Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Delete,null); Spacer(Modifier.width(8.dp)); Text("删除所选（${selected.size}）") } }
                item { Text("安全原则：扫描不会删除文件。只有你勾选并确认后，系统才会请求删除授权。", style=MaterialTheme.typography.bodySmall, color=Color.Gray) }
            }
        }
        if(confirmDelete) AlertDialog(onDismissRequest={confirmDelete=false},title={Text("确认删除？")},text={Text("将请求 Android 系统删除所选的 ${selected.size} 个文件。此操作可能无法撤销。")},confirmButton={TextButton(onClick={confirmDelete=false;onDelete(files.filter{it.uri.toString() in selected})}){Text("继续")}},dismissButton={TextButton(onClick={confirmDelete=false}){Text("取消")}})
    }
}
private fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "${bytes} B"
    val units = arrayOf("KB","MB","GB","TB"); var value=bytes.toDouble(); var i=-1
    do { value/=1024; i++ } while(value>=1024 && i<units.lastIndex)
    return String.format(Locale.getDefault(),"%.1f %s",value,units[i])
}
