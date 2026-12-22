package kz.utebayev.offlineassistant.gateway

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

class GatewayActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repo = KeyStoreRepo(this)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { GatewayScreen(repo) }
            }
        }
    }
}

@Composable
private fun GatewayScreen(repo: KeyStoreRepo) {
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.gateway_app_name), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.gateway_info), style = MaterialTheme.typography.bodyMedium)
        ProviderRegistry.all.forEach { ProviderCard(repo, it) }
    }
}

@Composable
private fun ProviderCard(repo: KeyStoreRepo, provider: CloudProvider) {
    val ctx = LocalContext.current
    var masked by remember { mutableStateOf(repo.maskedKey(provider.id)) }
    var savedModel by remember { mutableStateOf(repo.getModel(provider.id)) }
    var key by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(repo.getModel(provider.id) ?: "") }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(provider.displayName, style = MaterialTheme.typography.titleMedium)
            Text(masked?.let { stringResource(R.string.gateway_key_set, it) } ?: stringResource(R.string.gateway_key_missing))
            Text(stringResource(R.string.gateway_model_line, savedModel ?: stringResource(R.string.gateway_model_default)), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                value = key, onValueChange = { key = it }, singleLine = true,
                label = { Text(stringResource(R.string.gateway_api_key)) },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = model, onValueChange = { model = it }, singleLine = true,
                label = { Text(stringResource(R.string.gateway_model)) },
                placeholder = { Text(provider.defaultModel) },
                modifier = Modifier.fillMaxWidth(),
            )
            Row {
                Button(onClick = {
                    if (key.isNotBlank()) repo.setKey(provider.id, key)
                    repo.setModel(provider.id, model)
                    key = ""
                    masked = repo.maskedKey(provider.id)
                    savedModel = repo.getModel(provider.id)
                    Toast.makeText(ctx, R.string.gateway_saved, Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.gateway_save)) }
                TextButton(onClick = { repo.clearKey(provider.id); masked = null }) {
                    Text(stringResource(R.string.gateway_clear))
                }
            }
        }
    }
}
