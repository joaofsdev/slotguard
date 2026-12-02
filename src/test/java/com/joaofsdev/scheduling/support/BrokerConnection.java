package com.joaofsdev.scheduling.support;

import eu.rekawek.toxiproxy.Proxy;
import java.io.IOException;
import java.io.UncheckedIOException;

/** The application's network path to RabbitMQ, which a test can cut and restore. */
public final class BrokerConnection {

    private final Proxy proxy;

    BrokerConnection(Proxy proxy) {
        this.proxy = proxy;
    }

    /** Drops open connections and refuses new ones, as if the broker were down. */
    public void cut() {
        try {
            proxy.disable();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    public void restore() {
        try {
            proxy.enable();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
