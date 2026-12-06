package dev.caleb.hudlgrab.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caleb.hudlgrab.R
import dev.caleb.hudlgrab.ui.AppMenu
import dev.caleb.hudlgrab.ui.HOME_MENU
import dev.caleb.hudlgrab.ui.MenuItem
import dev.caleb.hudlgrab.ui.theme.Brand

/** Stub: Task 9 builds the real Home (library list, wide layout). */
@Composable
fun HomeScreen(
    signedIn: Boolean,
    onOpenHudl: () -> Unit,
    onPasteLink: () -> Unit,
    onMenu: (MenuItem) -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Brand.ink).statusBarsPadding()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.ic_logo_mark), contentDescription = null, Modifier.height(28.dp))
            Text(
                "Hudl-dl",
                Modifier.padding(start = 12.dp).weight(1f),
                color = Brand.text,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
            )
            AppMenu(HOME_MENU, onMenu)
        }
        Spacer(Modifier.height(16.dp))
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = onOpenHudl,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Brand.accent),
            ) { Text(if (signedIn) "Open Hudl" else "Sign in to Hudl") }
            OutlinedButton(onClick = onPasteLink, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Paste link", color = Brand.text)
            }
        }
    }
}
