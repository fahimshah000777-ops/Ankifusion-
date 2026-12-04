package com.example.di

import android.content.Context
import androidx.room.Room
import com.example.R
import com.example.data.anki.AnkiRepository
import com.example.data.local.CardDao
import com.example.data.local.CardDatabase
import com.example.data.repository.CardRepositoryImpl
import com.example.data.repository.PreferencesRepositoryImpl
import com.example.data.repository.SyncRepositoryImpl
import com.example.domain.repository.AnkiSourceRepository
import com.example.domain.repository.CardRepository
import com.example.domain.repository.PreferencesRepository
import com.example.domain.repository.SyncRepository
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    private fun ensureFirebaseInitialized(context: Context) {
        if (FirebaseApp.getApps(context).isEmpty()) {
            val initialized = FirebaseApp.initializeApp(context)
            if (initialized == null) {
                val options = FirebaseOptions.Builder()
                    .setApplicationId("1:000000000000:android:0000000000000000")
                    .setApiKey("test-api-key")
                    .setProjectId("demo-no-project")
                    .build()
                FirebaseApp.initializeApp(context, options)
            }
        }
    }

    @Provides
    @Singleton
    fun provideCardDatabase(@ApplicationContext context: Context): CardDatabase {
        return Room.databaseBuilder(
            context,
            CardDatabase::class.java,
            CardDatabase.DATABASE_NAME
        )
            .addMigrations(CardDatabase.MIGRATION_1_2)
            .fallbackToDestructiveMigration(false)
            .build()
    }

    @Provides
    fun provideCardDao(database: CardDatabase): CardDao = database.cardDao()

    @Provides
    @Singleton
    fun provideFirebaseAuth(@ApplicationContext context: Context): FirebaseAuth {
        ensureFirebaseInitialized(context)
        return Firebase.auth
    }

    @Provides
    @Singleton
    fun provideFirebaseFirestore(@ApplicationContext context: Context): FirebaseFirestore {
        ensureFirebaseInitialized(context)
        val databaseId = context.getString(R.string.firestore_database_id)
        return FirebaseFirestore.getInstance(databaseId)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindCardRepository(impl: CardRepositoryImpl): CardRepository

    @Binds
    @Singleton
    abstract fun bindAnkiSourceRepository(impl: AnkiRepository): AnkiSourceRepository

    @Binds
    @Singleton
    abstract fun bindSyncRepository(impl: SyncRepositoryImpl): SyncRepository

    @Binds
    @Singleton
    abstract fun bindPreferencesRepository(impl: PreferencesRepositoryImpl): PreferencesRepository
}
