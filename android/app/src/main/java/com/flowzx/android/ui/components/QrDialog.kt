package com.flowzx.android.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowzx.android.R
import com.flowzx.android.data.QrImage
import com.flowzx.android.i18n.str
import com.flowzx.android.ui.theme.LocalConduitColors

/** 供另一台设备扫码导入。深色主题下也保持白底黑码，否则部分扫码器认不出。 */
@Composable
fun QrDialog(title: String, content: String, onDismiss: () -> Unit) {
    val c = LocalConduitColors.current
    val image = remember(content) { QrImage.encode(content)?.asImageBitmap() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (image == null) {
                    Text(str(R.string.qr_too_long), fontSize = 13.sp, color = c.warn)
                } else {
                    Image(
                        image, contentDescription = title,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                            .clip(RoundedCornerShape(8.dp)).background(Color.White).padding(6.dp)
                    )
                    Text(str(R.string.qr_hint), fontSize = 12.sp, color = c.fgDim)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(str(R.string.close)) } }
    )
}
