package com.wafuv.modrinth.di

import android.content.Context
import androidx.room.Room
import com.wafuv.modrinth.data.AppDatabase
import com.wafuv.modrinth.data.ModrinthApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

const val USER_AGENT = "sadd11/ModrinthClient/1.0 (https://github.com/sadd11)"

@Module
@InstallIn(SingletonComponent::class)
object Modules {
    @Provides @Singleton
    fun json() = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    @Provides @Singleton
    fun database(@ApplicationContext context: Context) =
        Room.databaseBuilder(context, AppDatabase::class.java, "modrinth.db").build()

    @Provides fun store(database: AppDatabase) = database.local()

    @Provides @Singleton
    fun api(json: Json): ModrinthApi {
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
            }.build()
        return Retrofit.Builder().client(client).baseUrl("https://api.modrinth.com/")
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build().create(ModrinthApi::class.java)
    }
}
