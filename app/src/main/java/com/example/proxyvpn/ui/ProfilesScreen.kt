package com.example.proxyvpn.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.proxyvpn.App
import com.example.proxyvpn.proxy.ProxyProfile
import com.example.proxyvpn.proxy.ProxyType
import com.example.proxyvpn.vpn.VpnController

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfilesScreen() {
    val repo = App.repo
    val profiles by repo.profiles.collectAsState()
    val selectedId by repo.selectedId.collectAsState()
    val vpn by VpnController.state.collectAsState()
    var editing by remember { mutableStateOf<ProxyProfile?>(null) }
    var choosingType by remember { mutableStateOf(false) }

    editing?.let { cur ->
        ProfileEditor(
            initial = cur,
            onSave = { repo.upsert(it); editing = null },
            onCancel = { editing = null },
        )
        return
    }

    Box(Modifier.fillMaxSize()) {
        if (profiles.isEmpty()) {
            Text(
                "Профилей пока нет.\nНажмите «+» или импортируйте ссылку из буфера на главном экране.",
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp)) {
            items(profiles, key = { it.id }) { p ->
                val state = rememberSwipeToDismissBoxState(confirmValueChange = {
                    if (it == SwipeToDismissBoxValue.EndToStart && !(vpn.active && p.id == selectedId)) {
                        repo.delete(p.id); true
                    } else false
                })
                SwipeToDismissBox(
                    state = state,
                    enableDismissFromStartToEnd = false,
                    backgroundContent = {
                        Box(Modifier.fillMaxSize().background(Color(0xFFE5392F)).padding(16.dp), contentAlignment = Alignment.CenterEnd) {
                            Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = Color.White)
                        }
                    },
                ) {
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { repo.select(p.id) }) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.title, style = MaterialTheme.typography.titleMedium)
                                Text(p.summary, style = MaterialTheme.typography.bodySmall)
                            }
                            if (p.id == selectedId) Icon(Icons.Default.Check, contentDescription = "Выбран")
                            IconButton(onClick = { editing = p }) { Icon(Icons.Default.Edit, contentDescription = "Изменить") }
                            IconButton(onClick = { if (!(vpn.active && p.id == selectedId)) repo.delete(p.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Удалить")
                            }
                        }
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = { choosingType = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
        ) { Icon(Icons.Default.Add, contentDescription = "Добавить") }
    }

    if (choosingType) {
        AlertDialog(
            onDismissRequest = { choosingType = false },
            title = { Text("Тип профиля") },
            text = {
                Column {
                    ProxyType.values().forEach { t ->
                        TextButton(onClick = {
                            choosingType = false
                            editing = ProxyProfile(
                                type = t,
                                port = when (t) {
                                    ProxyType.SOCKS5, ProxyType.SOCKS4 -> 1080
                                    ProxyType.HTTP -> 8080
                                    else -> 443
                                },
                                tlsMode = if (t == ProxyType.TROJAN) "tls" else "none",
                            )
                        }) { Text(t.label) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choosingType = false }) { Text("Отмена") } },
        )
    }
}
