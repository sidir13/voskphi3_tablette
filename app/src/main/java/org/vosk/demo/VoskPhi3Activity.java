package org.vosk.demo;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.os.Bundle;
import android.os.StatFs;
import android.util.Log;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONException;
import org.json.JSONObject;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;
import org.vosk.android.StorageService;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Random;

// Placeholders pour les classes manquantes (Doivent être créées si non existantes)
// Note: J'ai intégré les implémentations minimales des classes helper
// pour que le code compile, basées sur l'utilisation dans VoskPhi3Activity.
// Si vous avez les classes originales, utilisez-les.

// DÉBUT DES CLASSES HELPER POUR LA COMPILATION
class DatabaseHelper extends SQLiteOpenHelper {
    public static final String DATABASE_NAME = "VoskData.db";
    public static final String TABLE_NAME = "event_table";
    public static final String COL_1 = "ID";
    public static final String COL_2 = "MESSAGE";
    public static final String COL_3 = "YES_NO_VALUE";

    public DatabaseHelper(Context context) {
        super(context, DATABASE_NAME, null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("create table " + TABLE_NAME + " (ID INTEGER PRIMARY KEY AUTOINCREMENT, MESSAGE TEXT, YES_NO_VALUE INTEGER)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_NAME);
        onCreate(db);
    }

    public boolean insertData(String message, int yesNoValue) {
        SQLiteDatabase db = this.getWritableDatabase();
        android.content.ContentValues contentValues = new android.content.ContentValues();
        contentValues.put(COL_2, message);
        contentValues.put(COL_3, yesNoValue);
        long result = db.insert(TABLE_NAME, null, contentValues);
        return result != -1;
    }

    public Cursor getAllData() {
        SQLiteDatabase db = this.getWritableDatabase();
        return db.rawQuery("select * from " + TABLE_NAME, null);
    }
}

class DbDataProcessor {
    private final DatabaseHelper dbHelper;

    public DbDataProcessor(DatabaseHelper dbHelper) {
        this.dbHelper = dbHelper;
    }

    /**
     * Calcule et formate le ratio local (1s/Total) des événements.
     */
    public String getFormattedRatioStats() {
        Cursor res = dbHelper.getAllData();
        int totalCount = res.getCount();
        int countOnes = 0;

        while (res.moveToNext()) {
            // COL_3 est l'index 2 (0=ID, 1=MESSAGE, 2=YES_NO_VALUE)
            int value = res.getInt(2); 
            if (value == 1) {
                countOnes++;
            }
        }
        res.close();

        if (totalCount == 0) {
            return "Ratio LOCAL 1s/Total: 0/0";
        }

        double ratio = (double) countOnes / totalCount;
        return String.format("Ratio LOCAL 1s/Total: %d/%d (%.1f%%)", countOnes, totalCount, ratio * 100);
    }
    
    /**
     * Récupère et formate les 10 dernières entrées de la base de données.
     */
    public String getFormattedDbLog() {
        Cursor res = dbHelper.getAllData();
        int rowCount = res.getCount();

        if (rowCount == 0) {
            return "DB: Aucune donnée trouvée.";
        }

        StringBuilder buffer = new StringBuilder();
        buffer.append("DB Log (10 derniers événements, Total: ").append(rowCount).append("):\n---\n");
        
        // Aller à la fin pour lire en sens inverse
        res.moveToLast();
        int recordsToShow = 0;

        do {
            if (recordsToShow >= 10) break;
            
            String id = res.getString(0);
            String message = res.getString(1);
            String value = res.getString(2);
            
            buffer.append("ID: ").append(id)
                  .append(" | V: ").append(value)
                  .append(" | Msg: ").append(message)
                  .append("\n");
            recordsToShow++;
        } while (res.moveToPrevious());
        
        res.close();
        return buffer.toString();
    }
}

// Les classes WebhookManager et Phi3InferenceManager étaient déjà dans le code original comme private static class,
// je les laisse à la fin de la classe principale.
// FIN DES CLASSES HELPER POUR LA COMPILATION

public class VoskPhi3Activity extends AppCompatActivity implements RecognitionListener { 

    private static final String TAG = "VoskPhi3Activity";
    private static final int PERMISSIONS_REQUEST_RECORD_AUDIO = 1;
    
    // CORRECTION APPORTÉE : Déclaration de la constante manquante pour le timeout (40s)
    private static final long COMMAND_MODE_TIMEOUT = 40000; 
    
    // VARIABLES POUR LE HOTWORD (Mot-Clé)
    private static final String HOTWORD = "hello"; 
    private boolean isAwaitingHotword = true; // État d'attente du mot-clé

    // Vues
    private TextView resultView;
    private Button recognizeMicButton;
    private EditText chatInput; 
    private Button sendButton; 
    private TextView chatResponseView; 
    private Button viewDbButton; 
    private TextView ratioLocalDisplay;
    private TextView ratioGlobalDisplay;
    private TextView statusVosk;
    private TextView statusPhi3;
    private TextView systemStatsView;

    // Gestionnaires
    private SpeechService speechService;
    private Model voskModel;
    private DatabaseHelper myDb;
    private DbDataProcessor dataProcessor; 
    private WebhookManager webhookManager; 
    private Phi3InferenceManager phi3Manager; // Note: La classe est vide, mais le gestionnaire est présent.
    
    private boolean isListening = false;
    private boolean isInitialized = false;
    private boolean isDestroyed = false;
    private Random random;
    private android.os.Handler statsHandler;
    private Runnable statsRunnable;
    
    // Handler pour le timeout du mode commande
    private android.os.Handler commandTimeoutHandler;
    private Runnable commandTimeoutRunnable;

    // Variables pour le calcul du CPU
    private boolean hasStoredCpuValues = false;
    private long previousIdle = 0;
    private long previousCpu = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        try {
            // Note : Nécessite un layout 'main.xml' avec les IDs suivants :
            // R.id.result_text, R.id.recognize_mic, R.id.chat_input, R.id.send_button, 
            // R.id.chat_response, R.id.view_db_button, R.id.ratio_local_display, 
            // R.id.ratio_global_display, R.id.status_vosk, R.id.status_phi3, R.id.system_stats
            setContentView(R.layout.main);
            
            // Initialisation des vues
            resultView = findViewById(R.id.result_text);
            recognizeMicButton = findViewById(R.id.recognize_mic); 
            chatInput = findViewById(R.id.chat_input);
            sendButton = findViewById(R.id.send_button);
            chatResponseView = findViewById(R.id.chat_response);
            viewDbButton = findViewById(R.id.view_db_button);
            ratioLocalDisplay = findViewById(R.id.ratio_local_display); 
            ratioGlobalDisplay = findViewById(R.id.ratio_global_display); 
            statusVosk = findViewById(R.id.status_vosk);
            statusPhi3 = findViewById(R.id.status_phi3);
            systemStatsView = findViewById(R.id.system_stats);

            // Initialisation des gestionnaires
            myDb = new DatabaseHelper(this);
            dataProcessor = new DbDataProcessor(myDb); 
            webhookManager = new WebhookManager(); 
            // Initialisation du Phi3InferenceManager (simulé)
            phi3Manager = new Phi3InferenceManager(); 
            random = new Random();
            commandTimeoutHandler = new android.os.Handler();
            
            // Statut initial
            updateStatusDisplay();
            
            setupRecognizeMicButton();
            setupSendButton(); 
            setupViewDbButton(); 
            
            // Mise à jour initiale des ratios
            updateLocalRatioDisplay();
            ratioGlobalDisplay.setText("Ratio GLOBAL 0s/Total: Prêt.");

            // Initialisation de Vosk
            LibVosk.setLogLevel(LogLevel.INFO);
            checkPermissionsAndInit();
            
            // Démarrage de la surveillance des stats système
            startSystemStatsMonitoring();
            
        } catch (Exception e) {
            Log.e(TAG, "Erreur critique dans onCreate", e);
            Toast.makeText(this, "Erreur de démarrage: " + e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    /**
     * Gère l'envoi (simulé) et la mise à jour des deux bandes de ratio.
     */
    private void processChatMessage() {
        final String message = chatInput.getText().toString().trim();

        if (message.isEmpty()) {
            Toast.makeText(VoskPhi3Activity.this, "Veuillez entrer un message.", Toast.LENGTH_SHORT).show();
            return;
        }

        final int yesNoValue = random.nextInt(2); 

        ratioGlobalDisplay.setText("Webhook en cours... ⏳");
        
        new Thread(() -> {
            
            // 1. SIMULATION DU WEBHOOK ET RÉCEPTION DU RATIO GLOBAL
            final String globalRatioText = webhookManager.sendDataAndFetchGlobalRatio(message, yesNoValue);

            // 2. ENREGISTREMENT DANS LA BASE DE DONNÉES LOCALE
            boolean isInserted = myDb.insertData(message, yesNoValue);

            // --- MISE À JOUR DE L'INTERFACE UTILISATEUR (UI) ---
            runOnUiThread(() -> {
                if (isInserted) {
                    Toast.makeText(VoskPhi3Activity.this, "Événement enregistré localement : " + yesNoValue, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(VoskPhi3Activity.this, "Échec de l'enregistrement DB.", Toast.LENGTH_SHORT).show();
                }
                
                if (globalRatioText != null) {
                    ratioGlobalDisplay.setText(globalRatioText); 
                } else {
                    ratioGlobalDisplay.setText("ERREUR SIMULATION.");
                }
                
                updateLocalRatioDisplay();
                chatInput.setText(""); 
            });

            // 3. INFÉRENCE PHI-3
            if (phi3Manager != null) { 
                runOnUiThread(() -> chatResponseView.setText("... 🧠 Phi-3 INFERENCE EN COURS ..."));
                // Remplacement de l'appel réel au LLM par une chaîne simulée
                String llmResponse = "J'ai bien reçu votre message et l'événement 0/1 a été enregistré."; 
                runOnUiThread(() -> chatResponseView.setText("🤖 Phi-3: " + llmResponse));
            } else {
                runOnUiThread(() -> chatResponseView.setText("❌ Phi-3 Manager non disponible. Veuillez l'initialiser."));
            }

        }).start(); 
    }
    
    /**
     * Traite le texte reconnu par STT et l'enregistre dans la DB
     */
    private void processSttResult(String recognizedText) {
        if (recognizedText == null || recognizedText.trim().isEmpty()) {
            Log.w(TAG, "Texte STT vide, ignoré");
            return;
        }

        final String cleanText = recognizedText.trim();
        final int yesNoValue = random.nextInt(2); // 0 ou 1 aléatoire

        new Thread(() -> {
            // Enregistrement dans la base de données locale
            boolean isInserted = myDb.insertData(cleanText, yesNoValue);

            runOnUiThread(() -> {
                if (isInserted) {
                    Log.i(TAG, "✅ STT enregistré: " + cleanText + " | Valeur: " + yesNoValue);
                } else {
                    Log.e(TAG, "❌ Échec enregistrement DB pour: " + cleanText);
                }
                
                // Mise à jour du ratio local
                updateLocalRatioDisplay();
            });
        }).start();
    }
    
    /**
     * Calcule et affiche le ratio LOCAL (1s/Total) directement depuis SQLite.
     */
    private void updateLocalRatioDisplay() {
        new Thread(() -> {
            final String localRatioText = dataProcessor.getFormattedRatioStats();
            runOnUiThread(() -> ratioLocalDisplay.setText(localRatioText));
        }).start();
    }

    // ====== GESTIONNAIRES D'INTERFACE ======

    private void setupRecognizeMicButton() { 
        recognizeMicButton.setOnClickListener(v -> { 
            if (isInitialized) {
                if (!isListening) {
                    // DÉMARRER LA RECONNAISSANCE VOCALE
                    startVoskListening();
                } else {
                    // ARRÊTER LA RECONNAISSANCE VOCALE
                    stopVoskListening();
                }
            } else {
                Toast.makeText(this, "Vosk non initialisé. Veuillez patienter.", Toast.LENGTH_SHORT).show();
            }
        });
    }
    
    /**
     * Démarre l'écoute Vosk en mode CONTINU (pas de timeout).
     * L'écoute ne s'arrête que si l'utilisateur clique sur le bouton Stop.
     */
    private void startVoskListening() {
        // Arrêter l'ancien service si actif
        if (speechService != null) {
            speechService.stop();
            speechService = null;
        }

        try {
            int sampleRate = 16000;
            int minBufSize = AudioRecord.getMinBufferSize(sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT);
            // Tentative de fixer le sample rate si le minimum est invalide
            if (minBufSize <= 0) {
                 // Utiliser un sample rate plus courant si le premier échoue
                 sampleRate = 44100;
                 minBufSize = AudioRecord.getMinBufferSize(sampleRate,
                            AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT);
            }
            if (minBufSize <= 0) {
                // Si la correction échoue, utiliser 16000 et ignorer le minBufSize
                sampleRate = 16000;
            }


            // Créer le Recognizer
            Recognizer rec = new Recognizer(voskModel, sampleRate);
            speechService = new SpeechService(rec, sampleRate);
            
            // IMPORTANT : Pas de timeout Vosk ! Écoute continue jusqu'à ce que l'utilisateur arrête
            speechService.startListening(this);
            
            isListening = true;
            recognizeMicButton.setText("Arrêter l'écoute");
            
            if (isAwaitingHotword) {
                resultView.setText("👂 En écoute continue... Dites '" + HOTWORD.toUpperCase() + "'");
            } else {
                resultView.setText("🎤 MODE COMMANDE ACTIF - Parlez librement");
            }
            
            Log.d(TAG, "Reconnaissance vocale démarrée en mode CONTINU");
        } catch (IOException e) {
            Log.e(TAG, "Erreur démarrage reconnaissance vocale", e);
            Toast.makeText(this, "Erreur Vosk: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            setErrorState("Erreur: " + e.getMessage());
        }
    }
    
    /**
     * Arrête complètement l'écoute et réinitialise l'état.
     */
    private void stopVoskListening() {
        if (speechService != null) {
            speechService.stop();
            speechService.shutdown(); 
            speechService = null;
        }
        isListening = false;
        isAwaitingHotword = true; // Retour à l'état initial
        cancelCommandTimeout(); // Annuler le timeout
        recognizeMicButton.setText("Démarrer la reconnaissance");
        resultView.setText("Reconnaissance arrêtée. Cliquez pour redémarrer.");
        Log.d(TAG, "Reconnaissance vocale arrêtée");
    }
    
    /**
     * Démarre le timer de timeout pour retourner au mode hotword après 40s d'inactivité
     */
    private void startCommandTimeout() {
        // Annuler l'ancien timeout s'il existe
        cancelCommandTimeout();
        
        commandTimeoutRunnable = () -> {
            Log.i(TAG, "⏰ Timeout de 40s atteint - Retour au mode hotword");
            isAwaitingHotword = true;
            runOnUiThread(() -> {
                if (isListening) {
                    resultView.setText("⏰ Inactivité détectée\n👂 Retour au mode hotword... Dites '" + HOTWORD.toUpperCase() + "'");
                    Toast.makeText(VoskPhi3Activity.this, "Retour au mode hotword après inactivité", Toast.LENGTH_LONG).show();
                }
            });
        };
        
        // Démarrer le timer de 40 secondes
        commandTimeoutHandler.postDelayed(commandTimeoutRunnable, COMMAND_MODE_TIMEOUT);
        Log.d(TAG, "Timer de timeout démarré (40s)");
    }
    
    /**
     * Annule le timer de timeout
     */
    private void cancelCommandTimeout() {
        if (commandTimeoutRunnable != null) {
            commandTimeoutHandler.removeCallbacks(commandTimeoutRunnable);
            commandTimeoutRunnable = null;
            Log.d(TAG, "Timer de timeout annulé");
        }
    }
    
    /**
     * Réinitialise le timer de timeout (appelé à chaque nouvelle commande)
     */
    private void resetCommandTimeout() {
        if (!isAwaitingHotword && isListening) {
            startCommandTimeout();
            Log.d(TAG, "Timer de timeout réinitialisé");
        }
    }
    
    private void setupSendButton() {
        sendButton.setOnClickListener(v -> processChatMessage());
    }
    
    private void setupViewDbButton() {
        viewDbButton.setOnClickListener(v -> viewAllData());
    }

    private void viewAllData() {
        new Thread(() -> {
            final String finalResult = dataProcessor.getFormattedDbLog(); 
            runOnUiThread(() -> {
                chatResponseView.setText(finalResult); 
                Toast.makeText(VoskPhi3Activity.this, "Affichage des données de la DB.", Toast.LENGTH_SHORT).show();
            });
        }).start();
    }
    
    // ====== GESTION DES STATUTS D'INITIALISATION ======

    private void updateStatusDisplay() {
        // 1. Statut VOSK
        if (isInitialized) {
            statusVosk.setText("🟢 Vosk : Prêt (Modèle Chargé)");
            statusVosk.setTextColor(getResources().getColor(android.R.color.holo_green_dark));
            recognizeMicButton.setEnabled(true);
            recognizeMicButton.setText("Démarrer la reconnaissance");
        } else {
            statusVosk.setText("🔴 Vosk : Initialisation...");
            statusVosk.setTextColor(getResources().getColor(android.R.color.holo_red_dark));
            recognizeMicButton.setEnabled(false);
            recognizeMicButton.setText("Chargement...");
        }
        
        // 2. Statut PHI-3
        if (phi3Manager != null) { 
            statusPhi3.setText("🔵 Phi-3 : Actif (Simulé/Initialisé)");
            statusPhi3.setTextColor(getResources().getColor(android.R.color.holo_blue_dark));
        } else {
            statusPhi3.setText("🟡 Phi-3 : Non initialisé (Placeholder)");
            statusPhi3.setTextColor(getResources().getColor(android.R.color.holo_orange_dark));
        }
    }
    
    private void checkPermissionsAndInit() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.RECORD_AUDIO}, PERMISSIONS_REQUEST_RECORD_AUDIO);
        } else {
            loadVoskModel();
        }
    }
    
    private void loadVoskModel() {
        resultView.setText("Chargement du modèle Vosk...");
        
        // CHARGEMENT RÉEL DU MODÈLE VOSK
        StorageService.unpack(this, "model_vosk", "model",
            model -> {
                this.voskModel = model;
                this.isInitialized = true;
                Log.i(TAG, "✅ Vosk Model chargé avec succès");
                
                runOnUiThread(() -> {
                    resultView.setText("✅ Modèle Vosk prêt. Appuyez sur 'Démarrer la reconnaissance'");
                    updateStatusDisplay();
                    Toast.makeText(this, "Vosk initialisé avec succès!", Toast.LENGTH_SHORT).show();
                });
            },
            exception -> {
                Log.e(TAG, "❌ Échec du chargement du modèle Vosk", exception);
                this.isInitialized = false;
                
                runOnUiThread(() -> {
                    setErrorState("Échec du chargement du modèle: " + exception.getMessage());
                    updateStatusDisplay();
                    Toast.makeText(this, "Erreur Vosk: " + exception.getMessage(), Toast.LENGTH_LONG).show();
                });
            });
    }

    private void setErrorState(String message) {
        resultView.setText("❌ " + message);
        recognizeMicButton.setEnabled(false);
        statusVosk.setText("🔴 Vosk : Erreur");
        statusVosk.setTextColor(getResources().getColor(android.R.color.holo_red_dark));
    }

    @Override 
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults); 
        
        if (requestCode == PERMISSIONS_REQUEST_RECORD_AUDIO) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Log.i(TAG, "✅ Permission AUDIO accordée");
                loadVoskModel();
            } else {
                Log.e(TAG, "❌ Permission AUDIO refusée");
                Toast.makeText(this, "Permission audio refusée. Vosk ne fonctionnera pas.", Toast.LENGTH_LONG).show();
                setErrorState("Permission audio requise");
            }
        }
    }
    
    // ====== IMPLÉMENTATION DE RecognitionListener (Logique Hotword/Commande) ======
    
    @Override 
    public void onPartialResult(String hypothesis) { 
        String extractedText = extractTextFromJson(hypothesis);
        
        // Affichage du résultat partiel
        if (!extractedText.isEmpty()) {
            final String displayText = extractedText;
            runOnUiThread(() -> {
                if (isAwaitingHotword) {
                    resultView.setText("👂 En écoute: " + displayText);
                } else {
                    resultView.setText("🎤 COMMANDE: " + displayText);
                }
            });
        }
        Log.d(TAG, "VOSK PARTIAL: " + hypothesis);
    }
    
    /**
     * LOGIQUE SIMPLIFIÉE : 
     * - Si on attend le hotword et qu'il est détecté -> passer en mode commande
     * - En mode commande, TOUTES les phrases sont enregistrées
     * - Retour au mode hotword uniquement après 40s d'inactivité
     */
    @Override 
    public void onResult(String hypothesis) { 
        Log.i(TAG, "VOSK RESULT: " + hypothesis);
        
        final String extractedText = extractTextFromJson(hypothesis);
        
        if (extractedText.isEmpty()) {
            Log.d(TAG, "Résultat vide, on continue l'écoute");
            return;
        }
        
        runOnUiThread(() -> {
            if (isAwaitingHotword) {
                // MODE ATTENTE DU MOT-CLÉ
                if (extractedText.toLowerCase().contains(HOTWORD)) {
                    // MOT-CLÉ DÉTECTÉ !
                    isAwaitingHotword = false;
                    
                    // Enlève le mot-clé de la commande
                    final String commandText = extractedText.toLowerCase().replace(HOTWORD, "").trim();
                    
                    Log.i(TAG, "🔥 Mot-clé détecté ! Commande: " + commandText);
                    
                    resultView.setText("🟢 '" + HOTWORD.toUpperCase() + "' détecté !\n🎤 MODE COMMANDE ACTIF - Parlez librement");
                    Toast.makeText(this, "Mode commande activé ! Parlez maintenant.", Toast.LENGTH_LONG).show();
                    
                    // Démarrer le timer de 40 secondes
                    startCommandTimeout();
                    
                    // Si du texte suit immédiatement le hotword, l'enregistrer
                    if (!commandText.isEmpty()) {
                        processSttResult(commandText);
                    }
                    
                } else {
                    // Texte reconnu mais ce n'est pas le hotword
                    Log.d(TAG, "Texte ignoré (pas le hotword): " + extractedText);
                    resultView.setText("👂 En écoute: \"" + extractedText + "\"\n(Dites '" + HOTWORD.toUpperCase() + "')");
                }
                
            } else {
                // MODE COMMANDE - ENREGISTRER TOUTES LES PHRASES
                Log.i(TAG, "✅ COMMANDE reçue: " + extractedText);
                resultView.setText("✅ COMMANDE: " + extractedText + "\n🎤 MODE ACTIF - Continuez...");
                
                // Traitement et enregistrement dans la DB
                processSttResult(extractedText);
                
                // IMPORTANT : Réinitialiser le timer à chaque nouvelle commande
                resetCommandTimeout();
                
                // Ne PAS retourner au mode hotword - rester en mode commande
                // Le retour se fera automatiquement après 40s d'inactivité
            }
        });
    }
    
    @Override 
    public void onFinalResult(String hypothesis) { 
        onResult(hypothesis);
    }
    
    /**
     * Extrait le texte de la réponse JSON de Vosk (gère "text" et "partial")
     */
    private String extractTextFromJson(String jsonHypothesis) {
        try {
            JSONObject jsonObject = new JSONObject(jsonHypothesis);
            
            // 1. Essayer d'abord la clé 'text' (pour les résultats finaux)
            String text = jsonObject.optString("text", ""); 
            
            if (text.isEmpty()) {
                // 2. Si 'text' est vide, essayer la clé 'partial' (pour les résultats partiels)
                text = jsonObject.optString("partial", "");
            }
            
            return text.trim(); 
        } catch (JSONException e) {
            Log.e(TAG, "Erreur parsing JSON Vosk: " + jsonHypothesis, e);
            return "";
        }
    }
    
    /**
     * Timeout appelé si aucun son n'est détecté pendant longtemps.
     * En mode continu sans timeout explicite, cela ne devrait pas arriver souvent.
     */
    @Override 
    public void onTimeout() { 
        Log.w(TAG, "VOSK TIMEOUT (Silence prolongé détecté)"); 
        
        // En mode continu, on peut simplement logger et continuer
        // Pas besoin d'arrêter le service
        runOnUiThread(() -> {
            if (isListening) {
                Toast.makeText(this, "Silence détecté. En écoute continue...", Toast.LENGTH_SHORT).show();
            }
        });
    }
    
    @Override 
    public void onError(Exception exception) { 
        Log.e(TAG, "VOSK ERROR: " + exception.getMessage(), exception);
        
        runOnUiThread(() -> {
            resultView.setText("❌ Erreur Vosk: " + exception.getMessage() + "\nClic pour redémarrer.");
            Toast.makeText(VoskPhi3Activity.this, "Erreur: " + exception.getMessage(), Toast.LENGTH_LONG).show();
            
            // En cas d'erreur, arrêter proprement
            if (speechService != null) {
                speechService.stop();
                speechService = null;
            }
            isListening = false;
            isAwaitingHotword = true;
            recognizeMicButton.setText("Démarrer la reconnaissance");
        });
    }
    
    @Override 
    protected void onPause() { 
        super.onPause(); 
        if (speechService != null) {
            speechService.stop();
            Log.d(TAG, "SpeechService arrêté (onPause)");
        }
        stopSystemStatsMonitoring();
    }
    
    @Override
    protected void onResume() {
        super.onResume();
        if (!isDestroyed) {
            startSystemStatsMonitoring();
        }
    }
    
    @Override 
    protected void onDestroy() { 
        super.onDestroy(); 
        isDestroyed = true;
        
        stopSystemStatsMonitoring();
        cancelCommandTimeout(); // Nettoyer le timeout
        
        if (speechService != null) {
            speechService.stop();
            speechService.shutdown();
            Log.d(TAG, "SpeechService détruit");
        }
        
        if (voskModel != null) {
            voskModel.close();
            Log.d(TAG, "Modèle Vosk fermé");
        }
        
        if (myDb != null) {
            myDb.close();
            Log.d(TAG, "Database fermée");
        }
    }
    
    // ====== SURVEILLANCE DES STATS SYSTÈME ======
    
    /**
     * Démarre la surveillance en temps réel des statistiques système
     */
    private void startSystemStatsMonitoring() {
        if (statsHandler == null) {
            statsHandler = new android.os.Handler();
        }
        
        if (statsRunnable == null) {
            statsRunnable = new Runnable() {
                @Override
                public void run() {
                    updateSystemStats();
                    // Mise à jour toutes les 2 secondes
                    statsHandler.postDelayed(this, 2000);
                }
            };
        }
        
        // Démarrer immédiatement
        statsHandler.post(statsRunnable);
        Log.d(TAG, "Surveillance des stats système démarrée");
    }
    
    /**
     * Arrête la surveillance des statistiques système
     */
    private void stopSystemStatsMonitoring() {
        if (statsHandler != null && statsRunnable != null) {
            statsHandler.removeCallbacks(statsRunnable);
            Log.d(TAG, "Surveillance des stats système arrêtée");
        }
    }
    
    /**
     * Calcule et affiche les statistiques système en temps réel
     */
    private void updateSystemStats() {
        try {
            // 1. MÉMOIRE RAM
            android.app.ActivityManager activityManager = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            android.app.ActivityManager.MemoryInfo memoryInfo = new android.app.ActivityManager.MemoryInfo();
            activityManager.getMemoryInfo(memoryInfo);
            
            long totalRam = memoryInfo.totalMem;
            long availableRam = memoryInfo.availMem;
            long usedRam = totalRam - availableRam;
            double ramPercentage = (usedRam * 100.0) / totalRam;
            
            // 2. CPU (approximation via charge système)
            double cpuUsage = getCpuUsageEstimate();
            
            // 3. STOCKAGE
            StatFs statFs = new StatFs(android.os.Environment.getDataDirectory().getPath());
            long totalStorage = statFs.getTotalBytes();
            long availableStorage = statFs.getAvailableBytes();
            long usedStorage = totalStorage - availableStorage;
            double storagePercentage = (usedStorage * 100.0) / totalStorage;
            
            // 4. MÉMOIRE DE L'APP
            Runtime runtime = Runtime.getRuntime();
            long maxMemory = runtime.maxMemory();
            long usedMemory = runtime.totalMemory() - runtime.freeMemory();
            double appMemoryPercentage = (usedMemory * 100.0) / maxMemory;
            
            // Formatage de l'affichage
            final String statsText = String.format(
                "📊 STATS SYSTÈME\n" +
                "RAM: %.1f%% (%.1f/%.1f MB)\n" +
                "CPU: ~%.1f%%\n" +
                "Stockage: %.1f%% (%.1f/%.1f GB)\n" +
                "App RAM: %.1f%% (%.1f/%.1f MB)",
                ramPercentage, usedRam / (1024.0 * 1024.0), totalRam / (1024.0 * 1024.0),
                cpuUsage,
                storagePercentage, usedStorage / (1024.0 * 1024.0 * 1024.0), totalStorage / (1024.0 * 1024.0 * 1024.0),
                appMemoryPercentage, usedMemory / (1024.0 * 1024.0), maxMemory / (1024.0 * 1024.0)
            );
            
            runOnUiThread(() -> {
                if (systemStatsView != null && !isDestroyed) {
                    systemStatsView.setText(statsText);
                }
            });
            
        } catch (Exception e) {
            Log.e(TAG, "Erreur lors de la mise à jour des stats système", e);
        }
    }
    
    /**
     * Estime l'utilisation du CPU (méthode approximative basée sur /proc/stat)
     */
    private double getCpuUsageEstimate() {
        try {
            RandomAccessFile reader = new RandomAccessFile("/proc/stat", "r");
            String load = reader.readLine();
            reader.close();
            
            String[] toks = load.split(" +");
            long idle = Long.parseLong(toks[4]);
            long cpu = Long.parseLong(toks[1]) + Long.parseLong(toks[2]) + Long.parseLong(toks[3]);
            
            if (!hasStoredCpuValues) {
                previousIdle = idle;
                previousCpu = cpu;
                hasStoredCpuValues = true;
                return 0.0;
            }
            
            long idleDelta = idle - previousIdle;
            long cpuDelta = cpu - previousCpu;
            double usage = 100.0 * cpuDelta / (cpuDelta + idleDelta);
            
            previousIdle = idle;
            previousCpu = cpu;
            
            return Math.min(100.0, Math.max(0.0, usage));
            
        } catch (Exception e) {
            Log.w(TAG, "Impossible de lire les stats CPU, estimation par défaut", e);
            // Fallback: Estimation très grossière basée sur l'utilisation de la mémoire de l'application
            Runtime runtime = Runtime.getRuntime();
            long usedMemory = runtime.totalMemory() - runtime.freeMemory();
            return Math.min(100.0, (usedMemory * 100.0) / runtime.maxMemory() * 0.7);
        }
    }
    
    // ====== CLASSES PLACEHOLDER (Originales) ======
    
    private static class WebhookManager {
        public String sendDataAndFetchGlobalRatio(String message, int value) {
            Log.d(TAG, "Webhook SIMULÉ envoyé: Msg='" + message + "', Val=" + value);
            try {
                // Simulation d'une latence réseau
                Thread.sleep(1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "Ratio GLOBAL 0s/Total: 50/" + (new Random().nextInt(100) + 100) + " (SIMULÉ)";
        }
    }
    
    private static class Phi3InferenceManager {
        // Cette classe devrait contenir la logique d'appel à l'inférence Phi-3 (ex: via TFLite ou un serveur)
        // Elle est laissée vide comme dans votre code initial.
    }
}