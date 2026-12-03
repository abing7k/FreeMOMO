package com.freemomo.app.ui

import android.os.SystemClock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.delay

@Composable
internal fun ResetDataDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    nowMillis: () -> Long = SystemClock::elapsedRealtime
) {
    var step by remember { mutableIntStateOf(1) }
    var deadline by remember { mutableLongStateOf(0) }
    var secondsLeft by remember { mutableIntStateOf(5) }
    LaunchedEffect(deadline) {
        if (deadline == 0L) return@LaunchedEffect
        while (true) {
            val remaining = (deadline - nowMillis()).coerceAtLeast(0)
            secondsLeft = ((remaining + 999) / 1000).toInt()
            if (remaining == 0L) break
            delay(minOf(remaining, 1_000L))
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("初始化本机数据（$step/3）") },
        text = {
            Text(
                when (step) {
                    1 -> "初始化将清除本机学习记录、选词、导入词书、设置及应用内备份。需要保留数据时，请先导出 ZIP 到应用外。"
                    2 -> "确认已保存需要保留的备份？导出的文件和 WebDAV 服务器上的文件仍会保留。"
                    else -> "再次确认永久清空本机数据。应用将关闭，再次打开时会初始化内置词书。"
                }
            )
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = {
            if (step < 3) {
                TextButton(onClick = {
                    step++
                    if (step == 3) deadline = nowMillis() + 5_000
                }) { Text(if (step == 1) "继续" else "进入最终确认") }
            } else {
                Button(
                    enabled = secondsLeft == 0,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("btn_confirm_reset"),
                    onClick = {
                        if (nowMillis() >= deadline) onConfirm()
                    }
                ) { Text(if (secondsLeft > 0) "确认清空（${secondsLeft}s）" else "确认清空") }
            }
        }
    )
}
