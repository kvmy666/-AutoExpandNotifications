package io.github.kvmy666.autoexpand

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.widget.ImageView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.kvmy666.autoexpand.ui.components.AppCheck
import io.github.kvmy666.autoexpand.ui.components.AppScreen
import io.github.kvmy666.autoexpand.ui.components.AppText
import io.github.kvmy666.autoexpand.ui.components.AppTextField
import io.github.kvmy666.autoexpand.ui.components.Hairline
import io.github.kvmy666.autoexpand.ui.theme.AppTheme
import io.github.kvmy666.autoexpand.ui.theme.AutoExpandTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AppListActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val prefs = getSharedPreferences("prefs", Context.MODE_PRIVATE)

        setContent {
            AutoExpandTheme {
                AppListScreen(prefs, onBack = { finish() })
            }
        }
    }
}

private data class AppInfo(
    val name: String,
    val packageName: String,
    val icon: Drawable
)

@Composable
private fun AppListScreen(prefs: SharedPreferences, onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = AppTheme.colors
    var searchQuery by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<AppInfo>?>(null) }
    var excludedApps by remember {
        mutableStateOf(prefs.getStringSet("excluded_apps", emptySet())?.toSet() ?: emptySet())
    }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val excluded = excludedApps
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .filter {
                    // Show user-installed apps, updated system apps (e.g. Gmail, Google Photos —
                    // pre-installed but updated via Play Store), any app with a launcher icon,
                    // and anything already excluded. Pure hidden system services stay out so the
                    // list stays usable.
                    val isUser           = it.flags and ApplicationInfo.FLAG_SYSTEM == 0
                    val isUpdatedSystem  = it.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
                    val hasLauncher      = pm.getLaunchIntentForPackage(it.packageName) != null
                    isUser || isUpdatedSystem || hasLauncher || it.packageName in excluded
                }
                .map { AppInfo(it.loadLabel(pm).toString(), it.packageName, it.loadIcon(pm)) }
                .sortedWith(
                    compareByDescending<AppInfo> { it.packageName in excluded }
                        .thenBy { it.name.lowercase() }
                )
        }
    }

    val filteredApps = remember(apps, searchQuery) {
        val list = apps ?: return@remember emptyList()
        if (searchQuery.isBlank()) list
        else {
            val q = searchQuery.lowercase()
            list.filter {
                it.name.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }
    }

    AppScreen(
        title = stringResource(R.string.excluded_apps_title),
        onBack = onBack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
        ) {
            AppTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                label = stringResource(R.string.search_hint),
                singleLine = true,
            )

            if (apps == null) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    AppText(
                        text = "Loading…",
                        style = AppTheme.type.bodySmall,
                        color = colors.muted,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        val isExcluded = app.packageName in excludedApps
                        val toggle = {
                            excludedApps = if (isExcluded) {
                                excludedApps - app.packageName
                            } else {
                                excludedApps + app.packageName
                            }
                            prefs.edit().putStringSet("excluded_apps", excludedApps).apply()
                            MainActivity.makePrefsWorldReadable(context)
                            MainActivity.broadcastPref(context, "excluded_apps", excludedApps.joinToString("\n"))
                        }

                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { toggle() }
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AndroidView(
                                    factory = { ctx ->
                                        ImageView(ctx).apply {
                                            scaleType = ImageView.ScaleType.FIT_CENTER
                                        }
                                    },
                                    modifier = Modifier.size(40.dp),
                                    update = { it.setImageDrawable(app.icon) }
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    AppText(
                                        text = app.name,
                                        style = AppTheme.type.body,
                                        color = colors.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    AppText(
                                        text = app.packageName,
                                        style = AppTheme.type.bodySmall,
                                        color = colors.muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(modifier = Modifier.width(16.dp))
                                AppCheck(
                                    checked = isExcluded,
                                    onCheckedChange = { toggle() },
                                )
                            }
                            Hairline()
                        }
                    }
                }
            }
        }
    }
}
