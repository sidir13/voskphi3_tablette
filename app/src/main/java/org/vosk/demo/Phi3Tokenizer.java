package org.vosk.demo;

import android.content.Context;
import android.util.Log;
import org.json.JSONObject; 
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.Map;
import java.util.Arrays;
import java.util.List;
import java.util.ArrayList;

/**
 * Gère le chargement du vocabulaire Phi-3 (via tokenizer.json)
 * et simule l'encodage/décodage (la logique BPE est très complexe en Java).
 */
public class Phi3Tokenizer {

    private static final String TAG = "Phi3Tokenizer";
    private static final String TOKENIZER_ASSET = "phi3/tokenizer.json";
    
    // IDs spéciaux de Phi-3
    public static final long EOS_TOKEN_ID = 32000; 
    public static final long BOS_TOKEN_ID = 1; 
    
    // Tokens pour le formatage du prompt (nécessaires pour Phi-3 Instruct)
    public static final long USER_TOKEN_ID = 32014;
    public static final long ASSISTANT_TOKEN_ID = 32015;
    
    // Les Maps pour le vocabulaire (peuvent être volumineuses)
    private Map<String, Long> vocabToId; 
    private Map<Long, String> idToVocab; 
    
    private boolean isInitialized = false;

    public Phi3Tokenizer(Context context) throws IOException {
        loadLocalVocabulary(context);
    }

    private void loadLocalVocabulary(Context context) throws IOException {
        vocabToId = new HashMap<>();
        idToVocab = new HashMap<>();
        
        try (BufferedReader reader = new BufferedReader(
                     new InputStreamReader(context.getAssets().open(TOKENIZER_ASSET), "UTF-8"))) {
            
            // LECTURE DU FICHIER EN STRING
            StringBuilder builder = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                builder.append(line);
            }
            
            // SIMULATION DU CHARGEMENT AVEC JSON (Pour la compilation)
            // Note: Le parsing réel des 'model.vocab' est TRES complexe. 
            // Nous fixons quelques IDs et simulons pour la structure.
            
            // Ici, vous devriez parser le JSON pour remplir vocabToId et idToVocab
            // JSONObject json = new JSONObject(builder.toString()); 
            
            // Fixer quelques IDs de base pour le test/décodage
            idToVocab.put(EOS_TOKEN_ID, "<|endoftext|>");
            idToVocab.put(BOS_TOKEN_ID, "<|beginoftext|>");
            idToVocab.put(USER_TOKEN_ID, "<|user|>");
            idToVocab.put(ASSISTANT_TOKEN_ID, "<|assistant|>");
            
            // Ajouter un token commun pour la simulation de l'encodage
            vocabToId.put("inférence", 1234L);
            idToVocab.put(1234L, "inférence");
            
            isInitialized = true;
            Log.i(TAG, "Tokenizer chargé (structure OK). Fichier lu.");

        } catch (Exception e) {
            Log.e(TAG, "Erreur de lecture ou de parsing JSON du Tokenizer. Vérifiez le chemin : " + TOKENIZER_ASSET, e);
            throw new IOException("Échec du chargement du tokenizer.", e);
        }
    }

    /**
     * Simule l'encodage du prompt en respectant le format d'instruction Phi-3.
     * Format: <|user|>\n{prompt}<|end|>\n<|assistant|>
     */
    public long[] encode(String text) {
        if (!isInitialized) {
            return new long[]{BOS_TOKEN_ID};
        }
        
        // --- LOGIQUE DE TOKENISATION RÉELLE MANQUANTE (BPE) ---
        // Simuler le schéma de chat Phi-3 pour le prompt
        
        // IDs: [BOS] + [USER_TOKEN] + tokens du prompt + [EOS] + [ASSISTANT_TOKEN]
        List<Long> inputIds = new ArrayList<>();
        inputIds.add(BOS_TOKEN_ID); 
        inputIds.add(USER_TOKEN_ID); 
        
        // Simuler l'encodage du texte de l'utilisateur
        String[] words = text.toLowerCase().split("\\s+");
        for (String word : words) {
            if (vocabToId.containsKey(word)) {
                 inputIds.add(vocabToId.get(word));
            } else {
                 // Tokens inconnus simulés pour le padding/UNK
                 inputIds.add(200L + (long)word.length());
            }
        }
        
        inputIds.add(EOS_TOKEN_ID);
        inputIds.add(ASSISTANT_TOKEN_ID);

        Log.d(TAG, "Tokenisation simulée, taille: " + inputIds.size());
        
        // Convertir la liste en tableau long[]
        long[] result = new long[inputIds.size()];
        for (int i = 0; i < inputIds.size(); i++) {
            result[i] = inputIds.get(i);
        }
        return result;
    }

    /**
     * Décode un seul token ID. 
     */
    public String decode(long tokenId) {
        if (idToVocab.containsKey(tokenId)) {
            return idToVocab.get(tokenId);
        }
        
        // Tokens de réponse simulés (pour la démo)
        if (tokenId == 234L) return "Je suis ";
        if (tokenId == 235L) return "prêt à ";
        if (tokenId == 236L) return "générer ";
        if (tokenId == 237L) return "la réponse ";
        if (tokenId == 238L) return "finale.";
        
        return " [UNK]";
    }

    /**
     * Décode une séquence complète de tokens.
     */
    public String decodeSequence(long[] tokenIds) {
        StringBuilder sb = new StringBuilder();
        for (long id : tokenIds) {
            if (id == EOS_TOKEN_ID) {
                break; // Arrête le décodage après EOS
            }
            sb.append(decode(id));
        }
        // Nettoyage des balises de début/fin
        String result = sb.toString();
        result = result.replace(idToVocab.get(BOS_TOKEN_ID), "");
        result = result.replace(idToVocab.get(USER_TOKEN_ID), "");
        result = result.replace(idToVocab.get(ASSISTANT_TOKEN_ID), "").trim();
        return result;
    }
}