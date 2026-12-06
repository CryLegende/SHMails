package org.Cry_Legende.sHMails.manager;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StorageThreadTest {

    private static final Logger LOGGER = Logger.getLogger("test");

    @Test
    void tasksRunOneByOneInOrder() throws InterruptedException {
        StorageThread storage = new StorageThread("essai", LOGGER);
        List<Integer> done = new CopyOnWriteArrayList<>();
        // demandées depuis plusieurs fils : chacun voit ses tâches passer dans l'ordre où il les a données
        Thread[] threads = new Thread[4];
        for (int t = 0; t < threads.length; t++) {
            int base = t * 1000;
            threads[t] = new Thread(() -> {
                for (int i = 0; i < 500; i++) {
                    int n = base + i;
                    storage.submit(() -> done.add(n));
                }
            });
            threads[t].start();
        }
        for (Thread thread : threads) thread.join();
        assertTrue(storage.stop(10));
        assertEquals(2000, done.size());
        for (int t = 0; t < threads.length; t++) {
            int base = t * 1000;
            List<Integer> mine = done.stream().filter(n -> n >= base && n < base + 1000).toList();
            assertEquals(IntStream.range(base, base + 500).boxed().toList(), mine);
        }
    }

    @Test
    void stopWaitsForQueuedWrites() {
        StorageThread storage = new StorageThread("essai", LOGGER);
        List<Integer> written = new CopyOnWriteArrayList<>();
        for (int i = 0; i < 50; i++) {
            int n = i;
            storage.submit(() -> {
                try {
                    Thread.sleep(2);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                written.add(n);
            });
        }
        assertTrue(storage.stop(10));
        assertEquals(50, written.size());
    }

    @Test
    void taskAfterStopRunsRightAway() {
        StorageThread storage = new StorageThread("essai", LOGGER);
        storage.stop(1);
        List<String> written = new CopyOnWriteArrayList<>();
        storage.submit(() -> written.add("pendant l'arrêt"));
        assertEquals(List.of("pendant l'arrêt"), written);
    }

    @Test
    void failingTaskDoesNotStopTheThread() throws InterruptedException {
        StorageThread storage = new StorageThread("essai", LOGGER);
        CountDownLatch after = new CountDownLatch(1);
        storage.submit(() -> {
            throw new IllegalStateException("essai");
        });
        storage.submit(after::countDown);
        assertTrue(after.await(5, TimeUnit.SECONDS));
        assertTrue(storage.stop(5));
    }
}
