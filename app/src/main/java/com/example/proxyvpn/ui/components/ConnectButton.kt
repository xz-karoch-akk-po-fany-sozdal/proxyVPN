package com.example.proxyvpn.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.proxyvpn.ui.theme.StatusGray
import com.example.proxyvpn.ui.theme.StatusGreen
import com.example.proxyvpn.ui.theme.StatusOrange
import com.example.proxyvpn.ui.theme.StatusRed
import com.example.proxyvpn.vpn.VpnState

fun statusColor(s: VpnState): Color = when (s) {
    VpnState.DISCONNECTED -> StatusGray
    VpnState.CONNECTING -> StatusOrange
    VpnState.CONNECTED -> StatusGreen
    VpnState.ERROR -> StatusRed
}

@Composable
fun ConnectButton(state: VpnState, active: Boolean, onClick: () -> Unit) {
    val color = statusColor(state)
    val label = when {
        active && state == VpnState.CONNECTING -> "Подключение…"
        active -> "Отключить"
        else -> "Подключить"
    }
    Box(
        modifier = Modifier
            .size(200.dp)
            .border(6.dp, color.copy(alpha = 0.35f), CircleShape)
            .padding(12.dp)
            .clip(CircleShape)
            .background(color)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = when (state) {
                    VpnState.CONNECTED -> "ВКЛ"
                    VpnState.CONNECTING -> "…"
                    VpnState.ERROR -> "!"
                    VpnState.DISCONNECTED -> "ВЫКЛ"
                },
                color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold,
            )
            Text(
                text = label, color = Color.White.copy(alpha = 0.9f),
                style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
            )
        }
    }
}
