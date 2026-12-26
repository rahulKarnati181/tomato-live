package com.rahulkarnati.tomato.dispatch;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
public class DispatchWorker {
    private static final int WORKERS = 4;

    private final DispatchQueue queue;
    private final DispatchService dispatch;
    private final OfferRepository offers;

    private final ExecutorService pool = Executors.newFixedThreadPool(WORKERS);
    private volatile boolean running = true;

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        for (int i = 0; i < WORKERS; i++) pool.submit(this::work);
    }

    private void work() {
        while (running) {
            try {
                UUID orderId = queue.take();
                if (orderId != null) dispatch.dispatch(orderId);
            } catch (Exception e) {
                if (!running) return;
                log.warn("Dispatch failed, the sweeper will retry it", e);
                pause();   // don't spin if Redis or Postgres is down
            }
        }
    }

    // safety net: expired offers, all riders busy, or a job lost in a crash
    @Scheduled(fixedDelay = 2000)
    public void sweep() {
        offers.findOrdersWaiting(Instant.now()).forEach(queue::add);
    }

    private void pause() {
        try {
            Thread.sleep(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // on shutdown: let the workers finish before Redis and Postgres close
    @EventListener(ContextClosedEvent.class)
    public void stop() throws InterruptedException {
        running = false;
        pool.shutdown();
        pool.awaitTermination(5, TimeUnit.SECONDS);
    }
}