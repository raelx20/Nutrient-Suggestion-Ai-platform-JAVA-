package com.vitaledge.service;

import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

/**
 * Tracks whether the application is shutting down.
 *
 * <p>B10: on shutdown, this flag is set so that the
 * {@link com.vitaledge.web.filter.ShutdownDrainFilter} can reject new requests
 * with 503, allowing in-flight requests to complete while preventing new ones
 * from being accepted during container shutdown.</p>
 */
@Component
public class ShutdownFlag {

    private volatile boolean shuttingDown = false;

    public boolean isShuttingDown() {
        return shuttingDown;
    }

    @PreDestroy
    public void shutdown() {
        shuttingDown = true;
    }
}
