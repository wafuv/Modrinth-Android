package com.wafuv.modrinth.data

import com.wafuv.modrinth.R
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Entity data class CachedResponse(@PrimaryKey val key: String, val body: String, val stored: Long)
@Entity data class Bookmark(@PrimaryKey val id: String, val title: String, val description: String, val icon: String?)
@Entity data class QueryEntry(@PrimaryKey val query: String, val time: Long)
@Entity data class DownloadEntry(@PrimaryKey val id: String, val name: String, val time: Long, val outputName: String? = null)
@Entity data class FilterPreset(@PrimaryKey val name: String, val filters: String)

@Entity
data class Watch(
    @PrimaryKey val key: String, val project: String, val title: String, val type: String,
    val game: String, val loader: String, val latest: String,
)

@Dao
interface LocalStore {
    @Query("SELECT * FROM CachedResponse WHERE `key` = :key")
    suspend fun cached(key: String): CachedResponse?
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun cache(entry: CachedResponse)
    @Query("DELETE FROM CachedResponse WHERE `key` IN (SELECT `key` FROM CachedResponse ORDER BY stored DESC LIMIT -1 OFFSET 250)")
    suspend fun trimCache()
    @Query("DELETE FROM CachedResponse")
    suspend fun clearCache()

    @Query("SELECT * FROM Bookmark ORDER BY title COLLATE NOCASE")
    fun bookmarks(): Flow<List<Bookmark>>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun bookmark(entry: Bookmark)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addBookmarks(entries: List<Bookmark>)
    @Query("DELETE FROM Bookmark WHERE id = :id")
    suspend fun removeBookmark(id: String)

    @Query("SELECT * FROM QueryEntry ORDER BY time DESC LIMIT 12")
    fun history(): Flow<List<QueryEntry>>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun remember(entry: QueryEntry)
    @Query("DELETE FROM QueryEntry WHERE query IN (SELECT query FROM QueryEntry ORDER BY time DESC LIMIT -1 OFFSET 12)")
    suspend fun trimHistory()
    @Query("DELETE FROM QueryEntry")
    suspend fun clearHistory()

    @Query("SELECT * FROM DownloadEntry ORDER BY time DESC")
    fun downloads(): Flow<List<DownloadEntry>>
    @Query("SELECT * FROM DownloadEntry WHERE id = :id")
    suspend fun download(id: String): DownloadEntry?
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun recordDownload(entry: DownloadEntry)
    @Query("UPDATE DownloadEntry SET outputName = :filename WHERE id = :id")
    suspend fun completeDownload(id: String, filename: String)
    @Query("DELETE FROM DownloadEntry WHERE id = :id")
    suspend fun removeDownload(id: String)

    @Query("SELECT * FROM Watch ORDER BY title")
    fun watches(): Flow<List<Watch>>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun watch(entry: Watch)
    @Query("DELETE FROM Watch WHERE `key` = :key")
    suspend fun removeWatch(key: String)
    @Query("UPDATE Watch SET latest = :next WHERE `key` = :key AND latest = :previous")
    suspend fun setLatest(key: String, previous: String, next: String)

    @Query("SELECT * FROM FilterPreset ORDER BY name COLLATE NOCASE")
    fun presets(): Flow<List<FilterPreset>>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun savePreset(entry: FilterPreset)
    @Query("DELETE FROM FilterPreset WHERE name = :name")
    suspend fun removePreset(name: String)
}

@Database(
    entities = [CachedResponse::class, Bookmark::class, QueryEntry::class, DownloadEntry::class, FilterPreset::class, Watch::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun local(): LocalStore
}

private val Context.settingsStore by preferencesDataStore("settings")

@Singleton
class AppSettings @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val store get() = context.settingsStore
    fun observe(name: String, default: String = "") = store.data.map { it[stringPreferencesKey(name)] ?: default }
    fun observeValues(names: List<String>) = store.data.map { preferences ->
        names.mapNotNull { name -> preferences[stringPreferencesKey(name)]?.takeIf(String::isNotEmpty) }
    }
    suspend fun set(name: String, value: String) {
        store.edit { it[stringPreferencesKey(name)] = value }
    }
}

@Suppress("DEPRECATION")
@Singleton
class TokenVault @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val prefs by lazy {
        EncryptedSharedPreferences.create(
            context, "credentials", MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }
    private val signedInState = MutableStateFlow(false)
    val signedIn = signedInState.asStateFlow()

    fun token(): String? = prefs.getString("token", null)
    suspend fun refresh() = withContext(Dispatchers.IO) { signedInState.value = token() != null }
    suspend fun set(token: String?) = withContext(Dispatchers.IO) {
        if (!prefs.edit().putString("token", token).commit()) throw UiError(R.string.err_credential_storage)
        signedInState.value = token != null
    }
}
