package org.vosk.demo; 

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

public class DatabaseHelper extends SQLiteOpenHelper {

    private static final String TAG = "DatabaseHelper";
    
    private static final String DATABASE_NAME = "ChatLog.db";
    private static final int DATABASE_VERSION = 1;
    public static final String TABLE_NAME = "messages";
    
    // Noms des colonnes
    public static final String COL_ID = "ID";
    public static final String COL_MESSAGE = "MESSAGE";
    public static final String COL_YES_NO = "YES_NO"; // 0 ou 1
    public static final String COL_TIMESTAMP = "TIMESTAMP"; // Ajout d'un horodatage pour le tri

    public DatabaseHelper(Context context) {
        // Le constructeur est correct
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        // Requête de création de la table (ajout de la colonne TIMESTAMP)
        String CREATE_TABLE = "CREATE TABLE " + TABLE_NAME + " (" +
                COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT," +
                COL_MESSAGE + " TEXT," +
                COL_YES_NO + " INTEGER," +
                COL_TIMESTAMP + " DATETIME DEFAULT CURRENT_TIMESTAMP" + // Colonne pour l'horodatage
                ")";
        db.execSQL(CREATE_TABLE);
        Log.i(TAG, "Table " + TABLE_NAME + " créée avec succès.");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // La logique de mise à jour est correcte
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_NAME);
        onCreate(db);
        Log.w(TAG, "Mise à jour de la DB de la version " + oldVersion + " à " + newVersion);
    }

    public boolean insertData(String message, int yesNoValue) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues contentValues = new ContentValues();
        
        // La méthode d'insertion est correcte
        contentValues.put(COL_MESSAGE, message);
        contentValues.put(COL_YES_NO, yesNoValue);

        // Pas besoin d'ajouter TIMESTAMP, car le DEFAULT CURRENT_TIMESTAMP le gère.
        
        long result = db.insert(TABLE_NAME, null, contentValues);
        
        if (result == -1) {
            Log.e(TAG, "Échec de l'insertion de la donnée: " + message);
            // Fermer la DB après utilisation si elle est ouverte ici.
            // Cependant, SQLiteOpenHelper gère souvent l'état de la DB, mais fermons le curseur/db dans les méthodes qui les créent.
            return false;
        } else {
            Log.i(TAG, "Insertion réussie, ID: " + result);
            return true;
        }
    }
    
    /**
     * Récupère toutes les données (à utiliser avec précaution sur de grandes tables).
     * @return Cursor contenant tous les enregistrements.
     */
    public Cursor getAllData() {
        // Pas besoin de getWritableDatabase si on ne fait que lire.
        SQLiteDatabase db = this.getReadableDatabase();
        // Tri par ID DESC pour afficher les plus récents en premier (optionnel, mais souvent utile)
        return db.rawQuery("SELECT * FROM " + TABLE_NAME + " ORDER BY " + COL_ID + " DESC", null);
    }

    /**
     * Récupère les statistiques pour le ratio LOCAL (compte les 1s/Total).
     * @return Tableau d'entiers [countOnes, totalCount].
     */
    public int[] getYesRatioStats() {
        SQLiteDatabase db = this.getReadableDatabase();
        int countOnes = 0;
        int totalCount = 0;

        // Compter les 1s
        Cursor cursorOnes = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_NAME + " WHERE " + COL_YES_NO + " = 1", null);
        if (cursorOnes.moveToFirst()) {
            countOnes = cursorOnes.getInt(0);
        }
        cursorOnes.close();

        // Compter le total
        Cursor cursorTotal = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_NAME, null);
        if (cursorTotal.moveToFirst()) {
            totalCount = cursorTotal.getInt(0);
        }
        cursorTotal.close();

        // Retourner un tableau des deux valeurs
        return new int[]{countOnes, totalCount};
    }
}