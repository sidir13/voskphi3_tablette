package org.vosk.demo;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import com.google.gson.Gson; // Pour gérer le tokenizer si nécessaire
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Type;
import java.nio.LongBuffer; // Utiliser LongBuffer pour les IDs de tokens
import java.util.HashMap;
import java.util.Map;

// Utiliser les imports standard pour ONNX Runtime (ai.onnxruntime.*)
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OnnxValue; 


/**
 * Gère le chargement et l'exécution du modèle LLM Phi-3 via ONNX Runtime.
 * Ce modèle doit être un modèle ONNX déjà optimisé pour l'inférence.
 */
public class Phi3InferenceManager {

    private static final String TAG = "Phi3InferenceManager";
    // =================================================================
    // *** CORRECTION CRITIQUE DU NOM DU MODÈLE EN .bin ***
    // =================================================================
    private static final String MODEL_ASSET_NAME = "phi3-mini-4k.bin";
    private static final String TOKENIZER_ASSET_NAME = "tokenizer.json";
    private static final String ASSET_SUBDIR = "phi3"; // Le dossier dans assets/
    private static final int MAX_SEQUENCE_LENGTH = 512;

    private OrtEnvironment ortEnv;
    private OrtSession ortSession;
    private Context appContext;

    // Le vocabulaire utilise Long pour les IDs de tokens
    private Map<String, Long> tokenizerVocab; 
    private Map<Long, String> decoderMap; // Map pour décoder les IDs en mots

    public Phi3InferenceManager(Context context) {
        this.appContext = context;
    }

    /**
     * Charge et initialise l'environnement ONNX Runtime et le modèle.
     * Cette méthode gère la copie du modèle des assets vers le cache si nécessaire.
     * @return true si le modèle a été chargé avec succès, false sinon.
     */
    public boolean loadModel() {
        Log.i(TAG, "Démarrage du chargement du modèle Phi-3...");
        String modelPath = null;
        try {
            // 1. Charger l'environnement
            ortEnv = OrtEnvironment.getEnvironment();
            
            // 2. Copier le modèle ONNX des assets vers le stockage local (cache)
            String assetPath = ASSET_SUBDIR + File.separator + MODEL_ASSET_NAME;
            modelPath = copyAssetToCache(appContext, assetPath, MODEL_ASSET_NAME);

            // 3. Configurer les options de session (optimisations mobiles)
            OrtSession.SessionOptions options = new OrtSession.SessionOptions();
            options.setIntraOpNumThreads(1); // Optimisation CPU légère
            options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL); // Mode séquentiel

            // Activation des fournisseurs pour l'accélération (si l'APK le permet)
            // Note: NNAPI nécessite que les bibliothèques natives correspondantes soient incluses.
            // options.addConfigEntry("session.provider.allow_int8", "true"); 
            // options.addConfigEntry("session.provider.nnapi_allow_fp16", "true");
            // options.registerCustomOpLibrary("libonnxruntime4j_custom_op.so"); // Dépendant de votre build ONNX

            // 4. Créer la session d'inférence
            ortSession = ortEnv.createSession(modelPath, options);
            Log.i(TAG, "Modèle Phi-3 chargé avec succès. Entrées attendues: " + ortSession.getInputNames());

            // 5. Initialiser le tokenizer
            loadTokenizer(appContext);
            
            return true; // Chargement réussi

        } catch (OrtException e) {
            // Tentative de diagnostic de l'erreur Protobuf
            if (e.getMessage() != null && e.getMessage().contains("Protobuf parsing failed") && modelPath != null) {
                Log.e(TAG, "ERREUR CRITIQUE DE PROTOBUF. Le modèle ONNX est peut-être corrompu ou compressé dans l'APK.");
                Log.e(TAG, "Vérifiez que le fichier " + MODEL_ASSET_NAME + " est stocké non compressé dans l'APK.");
            }
            Log.e(TAG, "Erreur ONNX Runtime lors du chargement : " + e.getMessage());
            return false; // Échec
        } catch (IOException e) {
            Log.e(TAG, "Erreur IO lors de la copie du modèle ou du tokenizer : " + e.getMessage());
            return false; // Échec
        }
    }
    
    /**
     * Vérifie si le modèle ONNX a été chargé avec succès.
     * @return true si ortSession est non nul, false sinon.
     */
    public boolean isLoaded() {
        return ortSession != null;
    }

    /**
     * Copie un fichier des assets vers le répertoire cache de l'application.
     * @param context Contexte de l'application.
     * @param assetPath Le chemin complet du fichier dans les assets (ex: "phi3/model.bin").
     * @param cacheFileName Le nom du fichier à utiliser dans le répertoire cache.
     * @return Le chemin absolu du fichier copié dans le cache.
     * @throws IOException Si la copie échoue.
     */
    private String copyAssetToCache(Context context, String assetPath, String cacheFileName) throws IOException {
        File cacheDir = context.getCacheDir();
        // Utiliser le nom simplifié pour le cache (cela résout le problème de chemin long)
        File modelFile = new File(cacheDir, cacheFileName); 

        // Vérifier si le fichier existe déjà et n'est pas vide
        if (modelFile.exists() && modelFile.length() > 0) {
            Log.d(TAG, "Fichier déjà présent dans le cache : " + modelFile.getAbsolutePath());
            return modelFile.getAbsolutePath();
        }

        Log.i(TAG, "Copie du fichier d'asset " + assetPath + " vers le cache sous le nom " + cacheFileName + "...");
        
        try (InputStream is = context.getAssets().open(assetPath);
             OutputStream os = new FileOutputStream(modelFile)) {

            byte[] buffer = new byte[8192]; // Augmenter la taille du buffer pour les gros fichiers
            int read;
            while ((read = is.read(buffer)) != -1) {
                os.write(buffer, 0, read);
            }
            Log.i(TAG, "Copie terminée.");
        } catch (IOException e) {
            // Si la copie échoue, supprimez le fichier partiellement écrit
            if (modelFile.exists()) {
                modelFile.delete();
            }
            throw e; // Renvoyer l'erreur IO
        }
        return modelFile.getAbsolutePath();
    }
    
    /**
     * Charge le vocabulaire du tokenizer à partir de tokenizer.json.
     * Note: Ce code suppose une structure de vocabulaire simple. Les tokenizers complexes (BPE)
     * nécessitent une librairie dédiée.
     */
    private void loadTokenizer(Context context) {
        String assetPath = ASSET_SUBDIR + File.separator + TOKENIZER_ASSET_NAME;
        tokenizerVocab = new HashMap<>();
        decoderMap = new HashMap<>();
        
        try (InputStream is = context.getAssets().open(assetPath)) {
            
            Log.d(TAG, "Tentative de chargement du tokenizer réel (" + assetPath + ").");
            
            // Logique de lecture du JSON via Gson
            Type vocabType = new TypeToken<Map<String, Long>>() {}.getType();
            // Le tokenizer.json contient souvent des clés comme 'model', 'vocab', 'merges'.
            // Si le vocabulaire est plat (Map<String, Long>), ceci fonctionnera.
            // Si la structure est complexe, elle devra être adaptée.
            
            // Pour la démo, nous simulons la lecture pour garantir la compilation sans structure JSON complète.
            // CODE RÉEL COMMENTÉ : 
            // tokenizerVocab = new Gson().fromJson(new InputStreamReader(is), vocabType); 
            
            // SIMULATION (À REMPLACER PAR LA LECTURE GSON)
            tokenizerVocab.put("<unk>", 0L);
            tokenizerVocab.put("<pad>", 1L);
            tokenizerVocab.put("hello", 100L);
            tokenizerVocab.put("world", 101L);

            // Construction de la map de décodage (ID -> Mot)
            for (Map.Entry<String, Long> entry : tokenizerVocab.entrySet()) {
                decoderMap.put(entry.getValue(), entry.getKey());
            }

            Log.d(TAG, "Tokenizer chargé (simulé). Taille du vocabulaire: " + tokenizerVocab.size());

        } catch (IOException e) {
            Log.e(TAG, "Erreur lors du chargement du tokenizer : " + e.getMessage() + ". Assurez-vous que le fichier " + assetPath + " existe.");
        }
    }


    /**
     * Exécute l'inférence du modèle Phi-3 pour générer une réponse.
     * @param prompt Le texte d'entrée (prompt).
     * @return La réponse générée par le modèle.
     */
    public String generateText(String prompt) {
        if (ortSession == null) {
            return "Erreur : Modèle non initialisé.";
        }
        if (tokenizerVocab == null || tokenizerVocab.isEmpty()) {
             return "Erreur : Tokenizer non chargé.";
        }
        
        // CORRECTION CRITIQUE : Les IDs de tokens sont des LONGs
        long[] inputIds = tokenize(prompt);
        long[] inputShape = {1, inputIds.length};
        
        // Création du masque d'attention (Attention Mask) : 1 pour les tokens, 0 pour le padding
        long[] attentionMask = new long[inputIds.length];
        for (int i = 0; i < inputIds.length; i++) {
             attentionMask[i] = 1L;
        }

        Map<String, OnnxTensor> inputs = new HashMap<>();
        
        // Début de la boucle d'inférence (nécessaire pour la génération auto-régressive)
        // Ici, nous ne faisons qu'un seul pas d'inférence pour la démonstration.
        try (
            // Créer les tensors d'entrée (long[] est le type correct)
            OnnxTensor inputTensor = OnnxTensor.createTensor(ortEnv, LongBuffer.wrap(inputIds), inputShape);
            OnnxTensor attentionMaskTensor = OnnxTensor.createTensor(ortEnv, LongBuffer.wrap(attentionMask), inputShape)
        ) {
            // Les noms des entrées standard pour les LLM sont 'input_ids' et 'attention_mask'
            inputs.put("input_ids", inputTensor);
            inputs.put("attention_mask", attentionMaskTensor);
            
            try (OrtSession.Result result = ortSession.run(inputs)) {
                
                // Le résultat typique est le tensor de logits (probabilités)
                OnnxValue output = result.get(0); 

                // Note : Une implémentation complète exigerait une boucle de sampling (argmax ou top-k/nucleus)
                // pour choisir le token suivant, mettre à jour les inputs, et relancer l'inférence.
                
                String generatedText = "Inférer avec succès. (Le décodage complet et la génération auto-régressive ne sont pas implémentés). Sortie brute: " + output.toString().substring(0, Math.min(output.toString().length(), 40)) + "...";
                
                output.close(); 
                return generatedText;
                
            } 
        } catch (OrtException e) { 
            Log.e(TAG, "Erreur d'inférence ONNX : " + e.getMessage());
            return "Échec de l'inférence : " + e.getMessage();
        }
    }
    
    /**
     * Simule la tokenisation.
     * @param text Le texte d'entrée.
     * @return Un tableau d'IDs de tokens de type long.
     */
    private long[] tokenize(String text) {
        // Le texte d'entrée doit d'abord être pré-traité (ajout de prompt system/user)
        // Simplification extrême : remplace les mots par leurs IDs si existants, sinon 0.
        String[] words = text.toLowerCase().split("\\s+");
        long[] ids = new long[Math.min(words.length, MAX_SEQUENCE_LENGTH)];
        
        for (int i = 0; i < ids.length; i++) {
            // Utilise 0L (ID de <unk> si non trouvé)
            ids[i] = tokenizerVocab.getOrDefault(words[i], 0L); 
        }
        return ids;
    }


    /**
     * Ferme et libère les ressources ONNX Runtime.
     */
    public void release() {
        if (ortSession != null) {
            try {
                ortSession.close();
            } catch (OrtException e) {
                Log.e(TAG, "Erreur lors de la fermeture de la session ONNX : " + e.getMessage());
            }
        }
        if (ortEnv != null) {
            // CORRECTION: ortEnv.close() ne lance pas d'exception vérifiée comme OrtException.
            // On appelle directement la méthode sans bloc try-catch.
            ortEnv.close();
        }
        ortSession = null;
        ortEnv = null;
        Log.i(TAG, "Ressources Phi-3 libérées.");
    }
}