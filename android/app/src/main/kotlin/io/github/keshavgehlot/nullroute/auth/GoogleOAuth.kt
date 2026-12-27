package io.github.keshavgehlot.nullroute.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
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
import io.github.keshavgehlot.nullroute.ui.Ic
import io.github.keshavgehlot.nullroute.ui.ItemRow
import io.github.keshavgehlot.nullroute.ui.TextTap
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
                val resolvedEmail = googleId.email.orEmpty().ifBlank { googleId.uniqueId }
                val profile = GoogleAccountProfile(
                    email = resolvedEmail,
                    displayName = googleId.displayName?.takeIf { it.isNotBlank() } ?: resolvedEmail,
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

/** Optional, and only shows who you are: nothing in the app needs an account. */
@Composable
fun GoogleAccountRow() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var account by remember { mutableStateOf(GoogleOAuth.savedAccount(context)) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val who = account
    ItemRow(
        who?.displayName ?: "Google account",
        body = problem ?: who?.email ?: if (busy) "Signing in…" else "Not signed in. Nothing here needs it.",
        icon = Ic.User,
        trailing = { TextTap(if (who == null) "Sign in" else "Sign out", enabled = !busy) {
            busy = true; problem = null
            scope.launch {
                if (who != null) { GoogleOAuth.signOut(context); account = null }
                else GoogleOAuth.signIn(context).onSuccess { account = it }.onFailure { problem = it.message }
                busy = false
            }
        } },
    )
}
