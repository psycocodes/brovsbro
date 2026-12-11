package com.brovsbro.app.data.session

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.brovsbro.app.data.model.Session
import com.brovsbro.app.data.model.User
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/** Persistence for the signed-in [Session]. Shared by the fake and the future API-backed repo. */
interface SessionStore {
    /** Emits the stored session (null if none) on collection, then on every change. */
    val session: Flow<Session?>

    suspend fun save(session: Session)

    suspend fun clear()
}

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "session")

/**
 * DataStore (Preferences) backed store. Note: the token is stored unencrypted in app-private
 * storage; move to Keystore-wrapped storage if the threat model requires it.
 */
class DataStoreSessionStore(context: Context) : SessionStore {
    private val dataStore = context.applicationContext.sessionDataStore

    override val session: Flow<Session?> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it.toSession() }

    override suspend fun save(session: Session) {
        dataStore.edit {
            it[TOKEN] = session.token
            it[USER_ID] = session.user.id
            it[EMAIL] = session.user.email
            it[DISPLAY_NAME] = session.user.displayName
            it[STREAK_DAYS] = session.user.streakDays
            it[TOTAL_POINTS] = session.user.totalPoints
        }
    }

    override suspend fun clear() {
        dataStore.edit { it.clear() }
    }

    private fun Preferences.toSession(): Session? {
        val token = this[TOKEN] ?: return null
        val id = this[USER_ID] ?: return null
        val email = this[EMAIL] ?: return null
        return Session(
            token = token,
            user = User(
                id = id,
                email = email,
                displayName = this[DISPLAY_NAME] ?: "",
                streakDays = this[STREAK_DAYS] ?: 0,
                totalPoints = this[TOTAL_POINTS] ?: 0,
            ),
        )
    }

    private companion object {
        val TOKEN = stringPreferencesKey("token")
        val USER_ID = stringPreferencesKey("user_id")
        val EMAIL = stringPreferencesKey("email")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val STREAK_DAYS = intPreferencesKey("streak_days")
        val TOTAL_POINTS = intPreferencesKey("total_points")
    }
}
