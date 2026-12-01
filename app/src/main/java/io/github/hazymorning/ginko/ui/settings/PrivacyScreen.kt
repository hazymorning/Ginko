package io.github.hazymorning.ginko.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hazymorning.ginko.R
import io.github.hazymorning.ginko.ui.common.BackButton
import io.github.hazymorning.ginko.ui.common.Group
import io.github.hazymorning.ginko.ui.common.GroupItem
import io.github.hazymorning.ginko.ui.common.screenBarColors
import io.github.hazymorning.ginko.ui.common.withoutBottom

/** What the app does with personal data, in short statements. */
@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val background = MaterialTheme.colorScheme.background
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.privacy_title)) },
                navigationIcon = { BackButton(onBack) },
                colors = screenBarColors(background),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding.withoutBottom())
                .verticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = padding.calculateBottomPadding() + 32.dp),
        ) {
            Group {
                STATEMENTS.forEachIndexed { index, (icon, text) ->
                    GroupItem(index = index, count = STATEMENTS.size, headline = stringResource(text), icon = icon)
                }
            }
        }
    }
}

private val STATEMENTS =
    listOf(
        R.drawable.ic_visibility_off to R.string.privacy_no_tracking,
        R.drawable.ic_no_accounts to R.string.privacy_no_account,
        R.drawable.ic_language to R.string.privacy_sandbox,
        R.drawable.ic_shield to R.string.privacy_shared_data,
        R.drawable.ic_my_location to R.string.privacy_location,
        R.drawable.ic_partly_cloudy to R.string.privacy_weather,
        R.drawable.ic_update to R.string.privacy_updates,
        R.drawable.ic_encrypted to R.string.privacy_home_assistant,
        R.drawable.ic_lan to R.string.privacy_local_http,
        R.drawable.ic_cloud_lock to R.string.privacy_backup,
    )
