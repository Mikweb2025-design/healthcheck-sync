package com.mikweb.healthchecksync.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mikweb.healthchecksync.R

/** Health Connect shows this screen when the user taps "privacy policy" / "why this data" in its permission dialog. */
class RationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            HcTheme {
                Surface {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                        PrivacyContent()
                        Button(onClick = { finish() }, modifier = Modifier.padding(top = 16.dp)) { Text(stringResource(R.string.btn_close)) }
                    }
                }
            }
        }
    }
}
