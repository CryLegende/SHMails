package org.Cry_Legende.sHMails.manager;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Fil de stockage unique des mails (SQLite ou fichiers YAML) : lectures et écritures passent une par une, dans l'ordre
 * où elles sont demandées, jamais sur le fil principal. Une boîte lue après une écriture la voit donc toujours, et
 * l'arrêt du plugin attend que tout ce qui a été demandé soit écrit.
 */
public final class StorageThread {

    private final Logger logger;
    private final ExecutorService executor;

    public StorageThread(String name, Logger logger) {
        this.logger = logger;
        this.executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * Ajoute une tâche à la file. Après l'arrêt, la tâche est faite tout de suite sur le fil appelant : une écriture
     * demandée pendant l'arrêt n'est jamais perdue.
     */
    public void submit(Runnable task) {
        try {
            executor.execute(() -> run(task));
        } catch (RejectedExecutionException stopped) {
            run(task);
        }
    }

    private void run(Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            logger.log(Level.SEVERE, "Erreur du stockage des mails", e);
        }
    }

    /**
     * Arrêt : termine les tâches déjà demandées (au plus {@code timeoutSeconds} secondes).
     *
     * @return vrai si tout a été fait
     */
    public boolean stop(long timeoutSeconds) {
        executor.shutdown();
        try {
            return executor.awaitTermination(timeoutSeconds, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
