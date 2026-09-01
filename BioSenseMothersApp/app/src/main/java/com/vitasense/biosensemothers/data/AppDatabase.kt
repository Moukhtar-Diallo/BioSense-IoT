package com.vitasense.biosensemothers.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Patient::class, Measurement::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun patientDao(): PatientDao
    abstract fun measurementDao(): MeasurementDao

    companion object {
        // v1 -> v2 : ajout de measurements.spo2Calibrated (cf. Measurement.kt).
        // isDemo faisait déjà partie du schéma v1 (ajouté avant tout
        // déploiement, donc sans migration nécessaire à l'époque) ; cette
        // migration démontre le bon pattern pour la suite : une vraie
        // ALTER TABLE plutôt qu'un fallback destructif qui effacerait les
        // données existantes à chaque évolution de schéma.
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE measurements ADD COLUMN spo2Calibrated INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "biosense_mothers.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    // Filet de sécurité seulement pour une rétrogradation (ex.
                    // reinstallation d'une version antérieure) : la migration
                    // explicite ci-dessus couvre le chemin de mise à jour normal.
                    .fallbackToDestructiveMigrationOnDowngrade()
                    .build().also { INSTANCE = it }
            }
        }
    }
}
