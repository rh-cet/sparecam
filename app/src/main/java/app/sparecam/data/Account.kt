package app.sparecam.data

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import kotlinx.coroutines.tasks.await

/**
 * Username and password login. Firebase expects an email address, so the
 * username is turned into a made-up one: "rohit" becomes "rohit@camapp.local".
 * The same rule is used when creating the account in the Firebase console.
 */
object Account {
    private const val DOMAIN = "camapp.local"

    private val auth: FirebaseAuth get() = FirebaseAuth.getInstance()

    val uid: String? get() = auth.currentUser?.uid

    val username: String?
        get() = auth.currentUser?.email?.substringBefore("@")

    val isLoggedIn: Boolean get() = auth.currentUser != null

    fun emailFor(username: String): String = "${username.trim().lowercase()}@$DOMAIN"

    /** Returns null on success, or a message to show the person. */
    suspend fun logIn(username: String, password: String): String? {
        if (username.isBlank() || password.isEmpty()) return "Enter your username and password."
        return try {
            auth.signInWithEmailAndPassword(emailFor(username), password).await()
            null
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            "That username and password don't match."
        } catch (e: FirebaseAuthInvalidUserException) {
            "There's no account with that username. Create it in the Firebase console."
        } catch (e: FirebaseNetworkException) {
            "No internet connection. Check Wi-Fi or mobile data and try again."
        } catch (e: Exception) {
            e.localizedMessage ?: "Couldn't log in. Try again."
        }
    }

    fun logOut() = auth.signOut()
}
