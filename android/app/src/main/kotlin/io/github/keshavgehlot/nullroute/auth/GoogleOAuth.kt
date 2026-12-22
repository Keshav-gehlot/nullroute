package io.github.keshavgehlot.nullroute.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import io.github.keshavgehlot.nullroute.R
import kotlinx.coroutines.launch

data class GoogleAccountProfile(
    val email: String,
    val displayName: String,
)

object GoogleOAuth {
    private const val PREFS = "nullroute_google_oauth"
    private const val KEY_EMAIL = "email"
    private const val KEY_NAME = "display_name"

    fun savedAccount(context: Context): GoogleAccountProfile? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val email = prefs.getString(KEY_EMAIL, null) ?: return null
        val name = prefs.getString(KEY_NAME, null).orEmpty().ifBlank { email }
        return GoogleAccountProfile(email = email, displayName = name)
    }

    private fun saveAccount(context: Context, profile: GoogleAccountProfile) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_EMAIL, profile.email)
            .putString(KEY_NAME, profile.displayName)
            .apply()
    }

    private fun clearSavedAccount(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    suspend fun signIn(context: Context): Result<GoogleAccountProfile> {
        val activity = context.findActivity()
            ?: return Result.failure(IllegalStateException("Google Sign-In requires an active screen."))
        val clientId = context.getString(R.string.google_oauth_web_client_id).trim()
        if (clientId.isEmpty()) {
            return Result.failure(IllegalStateException("Missing google_oauth_web_client_id."))
        }
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(false)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()
        return try {
            val response = CredentialManager.create(activity).getCredential(activity, request)
            val cred = response.credential
            if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val googleId = GoogleIdTokenCredential.createFrom(cred.data)
                val profile = GoogleAccountProfile(
                    email = googleId.id,
                    displayName = googleId.displayName?.takeIf { it.isNotBlank() } ?: googleId.id,
                )
                saveAccount(context.applicationContext, profile)
                Result.success(profile)
            } else {
                Result.failure(IllegalStateException("Unexpected credential type returned."))
            }
        } catch (_: GetCredentialCancellationException) {
            Result.failure(IllegalStateException("Sign-in cancelled."))
        } catch (_: NoCredentialException) {
            Result.failure(
                IllegalStateException(
                    "No Google account available. Confirm this app's package & SHA-1 are added in Google Cloud and your email is a test user.",
                ),
            )
        } catch (e: GoogleIdTokenParsingException) {
            Result.failure(IllegalStateException("Could not parse Google ID token: ${e.message}"))
        } catch (e: GetCredentialException) {
            Result.failure(IllegalStateException(e.message ?: "Google Sign-In failed."))
        }
    }

    suspend fun signOut(context: Context) {
        clearSavedAccount(context.applicationContext)
        runCatching {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}

@Composable
fun GoogleAccountCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var account by remember { mutableStateOf(GoogleOAuth.savedAccount(context)) }
    var busy by remember { mutableStateOf(false) }
    var statusError by remember { mutableStateOf<String?>(null) }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Google Account", style = MaterialTheme.typography.titleMedium)
            val current = account
            if (current != null) {
                Text(current.displayName, style = MaterialTheme.typography.bodyLarge)
                Text(
                    current.email,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        statusError = null
                        scope.launch {
                            GoogleOAuth.signOut(context)
                            account = null
                            busy = false
                        }
                    },
                ) { Text("Sign out") }
            } else {
                Text(
                    "Optional sign-in via Google Credential Manager. All local filtering works offline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        statusError = null
                        scope.launch {
                            val res = GoogleOAuth.signIn(context)
                            res.onSuccess { account = it }
                            res.onFailure { statusError = it.message }
                            busy = false
                        }
                    },
                ) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (busy) "Signing in…" else "Sign in with Google")
                    }
                }
            }
            statusError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
