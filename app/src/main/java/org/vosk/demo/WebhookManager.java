package org.vosk.demo;

import android.util.Log;
// Les imports pour java.net.* et org.json.JSONObject ne sont plus nécessaires 
// mais peuvent être commentés ou supprimés si vous êtes certain de rester en simulation.

public class WebhookManager {

    private static final String TAG = "WebhookManager (SIMULÉ)";
    
    // Compteur SIMULÉ pour le ratio des 0s au niveau "GLOBAL"
    private static int SIMULATED_GLOBAL_ZEROS = 0;
    private static int SIMULATED_GLOBAL_TOTAL = 0;


    /**
     * SIMULE l'envoi d'un webhook POST et la réception du ratio global.
     * @param message Le texte du message à envoyer (ignoré ici).
     * @param yesNoValue La valeur 0 ou 1 envoyée.
     * @return Le ratio GLOBAL SIMULÉ formaté (Compte les 0s/Total).
     */
    public String sendDataAndFetchGlobalRatio(String message, int yesNoValue) {
        
        // Simuler la latence réseau (500 ms)
        try {
            Thread.sleep(500); 
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        
        // Mettre à jour les compteurs globaux simulés
        SIMULATED_GLOBAL_TOTAL++;
        if (yesNoValue == 0) {
            SIMULATED_GLOBAL_ZEROS++;
        }

        // Calculer le ratio des 0s (GLOBAL)
        final int countZeros = SIMULATED_GLOBAL_ZEROS;
        final int totalCount = SIMULATED_GLOBAL_TOTAL;

        final double ratio = totalCount > 0 ? (double) countZeros / totalCount : 0.0;
        final double percentage = ratio * 100.0;
        
        String result = String.format("Ratio GLOBAL 0s/Total SIMULÉ: %d/%d (%.2f%%)", 
                             countZeros, totalCount, percentage);

        Log.i(TAG, "Simulation réussie. Ratio renvoyé : " + result);
        
        return result;
    }
}