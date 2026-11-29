package com.example.tvremote

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { RemoteScreen() } }
    }
}

@Composable
fun RemoteScreen() {
    var last by remember { mutableStateOf("Нажмите кнопку") }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
    ) {
        Text("ТВ-пульт", style = MaterialTheme.typography.headlineMedium)
        Text(last)
        Button(onClick = { last = "Вверх" }) { Text("▲") }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { last = "Влево" }) { Text("◀") }
            Button(onClick = { last = "OK" }) { Text("OK") }
            Button(onClick = { last = "Вправо" }) { Text("▶") }
        }
        Button(onClick = { last = "Вниз" }) { Text("▼") }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { last = "Громкость -" }) { Text("Гр -") }
            Button(onClick = { last = "Громкость +" }) { Text("Гр +") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { last = "Назад" }) { Text("Назад") }
            Button(onClick = { last = "Домой" }) { Text("Домой") }
        }
    }
}