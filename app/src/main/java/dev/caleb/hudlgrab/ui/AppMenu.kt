package dev.caleb.hudlgrab.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

enum class MenuItem(val label: String) {
    CHECK_UPDATES("Check for updates"),
    UPDATE_SETTINGS("Update settings…"),
    UPDATE_YTDLP("Update yt-dlp now"),
    SIGN_OUT("Sign out"),
    ABOUT("How it works"),
    COPY_STREAM("Copy stream link"),
    RELOAD("Reload"),
    CLEAR_CAPTURED("Clear captured list"),
}

private val SHARED = listOf(
    MenuItem.CHECK_UPDATES, MenuItem.UPDATE_SETTINGS, MenuItem.UPDATE_YTDLP, MenuItem.SIGN_OUT, MenuItem.ABOUT,
)

val HOME_MENU: List<MenuItem> = SHARED

val BROWSE_MENU: List<MenuItem> =
    listOf(MenuItem.COPY_STREAM, MenuItem.RELOAD, MenuItem.CLEAR_CAPTURED) + SHARED

@Composable
fun AppMenu(items: List<MenuItem>, onPick: (MenuItem) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Menu") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item.label) },
                    onClick = {
                        open = false
                        onPick(item)
                    },
                )
            }
        }
    }
}
