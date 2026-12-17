package com.sonia.etftogo.account

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException

/** Asks Google for an ID token for this app (iPhone `GoogleSignIn`, which uses Google's web page instead). */
interface GoogleIdTokens {
    /** The ID token, its nonce claim set to [hashedNonce]. Throws [AuthError] (closing the sheet: [AuthError.Cancelled]). */
    suspend fun idToken(context: Context, hashedNonce: String): String
    /** After 登出: Credential Manager forgets the account last used, so the next sign-in offers every account. */
    suspend fun forget(context: Context)
}

/**
 * Credential Manager's 「使用 Google 帳號登入」 button flow (`GetSignInWithGoogleOption`): Google's account chooser every
 * time, as the iPhone's page does with `prompt=select_account`, and an account can be added there.
 * https://developer.android.com/identity/sign-in/credential-manager-siwg-implementation
 */
class CredentialManagerGoogle(private val webClientId: String = CloudConfig.googleWebClientId) : GoogleIdTokens {
    override suspend fun idToken(context: Context, hashedNonce: String): String {
        if (webClientId.isBlank()) throw AuthError.Refused("Google 登入還沒設定完成，請稍後再試。")
        val option = GetSignInWithGoogleOption.Builder(webClientId).setNonce(hashedNonce).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val result = try {
            CredentialManager.create(context).getCredential(context, request)
        } catch (_: GetCredentialCancellationException) {
            throw AuthError.Cancelled
        } catch (_: GetCredentialInterruptedException) {
            throw AuthError.Cancelled
        } catch (_: NoCredentialException) {
            throw AuthError.Refused("這支手機沒有可用的 Google 帳號")
        } catch (_: GetCredentialException) {
            // Credential Manager's own text is in the system's words (often English): a fixed sentence instead.
            throw AuthError.Refused("Google 登入沒有完成，請稍後再試一次。")
        }
        val credential = result.credential
        if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw AuthError.Refused("Google 沒有回傳登入憑證")
        }
        return try {
            GoogleIdTokenCredential.createFrom(credential.data).idToken
        } catch (_: GoogleIdTokenParsingException) {
            throw AuthError.Refused("Google 沒有回傳登入憑證")
        }
    }

    override suspend fun forget(context: Context) {
        runCatching { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) }
    }
}
