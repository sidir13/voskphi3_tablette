package org.vosk.demo;

import android.database.Cursor;
import android.util.Log;

public class DbDataProcessor {

    private static final String TAG = "DbDataProcessor";
    private final DatabaseHelper dbHelper;

    public DbDataProcessor(DatabaseHelper helper) {
        // Le constructeur est correct
        this.dbHelper = helper;
    }

    /**
     * Lit les 10 dernières données de la DB et formate un log pour l'affichage.
     */
    public String getFormattedDbLog() {
        // Utiliser une requête ciblée au lieu de getAllData() qui pourrait être énorme
        Cursor res = null;
        
        try {
            // Récupérer les 10 derniers enregistrements, incluant TIMESTAMP
            res = dbHelper.getReadableDatabase().rawQuery(
                "SELECT * FROM " + DatabaseHelper.TABLE_NAME + 
                " ORDER BY " + DatabaseHelper.COL_ID + " DESC LIMIT 10", null);

            StringBuilder buffer = new StringBuilder();

            if (res.getCount() == 0) {
                return "La base de données est vide.";
            }

            buffer.append("--- 🔟 LOG BASE DE DONNÉES (10 Dernières Entrées) ---\n");
            
            // Récupérer les index des colonnes une seule fois
            int idIndex = res.getColumnIndex(DatabaseHelper.COL_ID);
            int messageIndex = res.getColumnIndex(DatabaseHelper.COL_MESSAGE);
            int yesNoIndex = res.getColumnIndex(DatabaseHelper.COL_YES_NO);
            // Optionnel : ajouter l'horodatage
            int timestampIndex = res.getColumnIndex(DatabaseHelper.COL_TIMESTAMP); 
            
            while (res.moveToNext()) {
                // Vérification de sécurité des index (peut arriver si la DB n'a pas la colonne)
                if (idIndex < 0 || messageIndex < 0 || yesNoIndex < 0) {
                    Log.e(TAG, "Une colonne DB est manquante.");
                    break; 
                }
                
                // Récupérer les données
                String id = res.getString(idIndex);
                String message = res.getString(messageIndex);
                String yesNo = res.getString(yesNoIndex);
                String timestamp = (timestampIndex >= 0) ? res.getString(timestampIndex) : "N/A";

                // Formatage amélioré
                buffer.append(String.format("ID: %s | %s\n", id, timestamp));
                buffer.append("  Message: ").append(message).append("\n");
                buffer.append("  Valeur: ").append(yesNo).append("\n");
                buffer.append("----------\n");
            }
            
            return buffer.toString();
            
        } catch (Exception e) {
            Log.e(TAG, "Erreur lors de la lecture des données de la DB.", e);
            return "❌ Erreur de lecture de la base de données : " + e.getMessage();
        } finally {
            // S'assurer que le curseur est fermé, même en cas d'erreur
            if (res != null) {
                res.close(); 
            }
        }
    }
    
    /**
     * Calcule le ratio LOCAL (1s/Total) directement depuis SQLite.
     */
    public String getFormattedRatioStats() {
        // L'appel à la méthode de DB est correct
        final int[] stats = dbHelper.getYesRatioStats();
        final int countOnes = stats[0];
        final int totalCount = stats[1];

        if (totalCount == 0) {
            return "Ratio LOCAL 1s/Total : 0/0 (Base vide)";
        }

        // Calcul du ratio et du pourcentage
        final double ratio = (double) countOnes / totalCount;
        final double percentage = ratio * 100.0;

        // Le formatage est correct (utilisant le formatage string)
        return String.format("Ratio LOCAL 1s/Total : %d/%d (%.2f%%)", 
                             countOnes, totalCount, percentage);
    }
}