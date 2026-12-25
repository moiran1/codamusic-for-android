package com.coda.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.android.ui.theme.LocalCodaPalette

/**
 * 全站统一全胶囊搜索 / 筛选栏（对齐鸿蒙 v0.8.4 `CodaSearchBar`）。
 * - 主搜索栏：`barHeight = 42.dp`（圆角 21dp）
 * - 页内筛选栏：`barHeight = 34.dp`（圆角 17dp）
 */
@Composable
fun CodaSearchBar(
    text: String,
    placeholder: String,
    onTextChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    barHeight: Dp = 34.dp,
    darkOverlay: Boolean = false,
    onSubmit: () -> Unit = {}
) {
    val palette = LocalCodaPalette.current
    val isLarge = barHeight >= 40.dp
    val shape = RoundedCornerShape(barHeight / 2)
    val bg = if (darkOverlay) Color(0x20FFFFFF) else palette.surfaceBg
    val border = if (darkOverlay) Color(0x36FFFFFF) else palette.hairline
    val iconColor = if (darkOverlay) Color(0xFF9A9AAA) else palette.textMuted
    val textColor = if (darkOverlay) Color(0xFFF5F5F7) else palette.textPrimary

    Row(
        modifier = modifier
            .height(barHeight)
            .clip(shape)
            .background(bg)
            .border(0.5.dp, border, shape)
            .padding(start = if (isLarge) 14.dp else 12.dp, end = if (isLarge) 10.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(if (isLarge) 17.dp else 15.dp)
        )
        Spacer(Modifier.width(if (isLarge) 8.dp else 6.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) {
                Text(
                    text = placeholder,
                    color = iconColor,
                    fontSize = if (isLarge) 14.sp else 12.sp,
                    maxLines = 1
                )
            }
            BasicTextField(
                value = text,
                onValueChange = onTextChange,
                singleLine = true,
                textStyle = TextStyle(color = textColor, fontSize = if (isLarge) 14.sp else 12.sp),
                cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (text.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(if (isLarge) 22.dp else 20.dp)
                    .clip(CircleShape)
                    .background(if (darkOverlay) Color(0x30FFFFFF) else palette.surfaceElevated)
                    .clickable { onTextChange("") },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "清空",
                    tint = if (darkOverlay) Color(0xFFCCCCCC) else palette.textSecondary,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
    }
}
