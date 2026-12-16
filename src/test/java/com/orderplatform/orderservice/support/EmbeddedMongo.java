package com.orderplatform.orderservice.support;

import de.flapdoodle.embed.mongo.distribution.Version;
import de.flapdoodle.embed.mongo.transitions.Mongod;
import de.flapdoodle.embed.mongo.transitions.RunningMongodProcess;
import de.flapdoodle.reverse.TransitionWalker;

/**
 * The MongoDB instance the integration tests run against.
 *
 * <p>Docker is not available in every build environment, so the integration tests use a real
 * {@code mongod} instead of a Testcontainers one. The instance is resolved in this order:
 *
 * <ol>
 *   <li>the {@code MONGODB_URI} environment variable or the {@code mongodb.uri} system property,
 *       if it points at a running MongoDB;</li>
 *   <li>a MongoDB installation on the machine, started as a child process;</li>
 *   <li>an embedded MongoDB, downloaded by flapdoodle.</li>
 * </ol>
 *
 * <p>All three are the same thing from the point of view of the test: a real MongoDB server that
 * speaks the real wire protocol.
 */
public final class EmbeddedMongo {

    private static String uri;

    private EmbeddedMongo() {
    }

    /** The connection string of the MongoDB instance, starting it on first use. */
    public static synchronized String connectionString() {
        if (uri == null) {
            uri = resolve();
        }
        return uri;
    }

    private static String resolve() {
        String configured = System.getProperty("mongodb.uri");
        if (configured == null || configured.isBlank()) {
            configured = System.getenv("MONGODB_URI");
        }
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        return LocalMongo.start().orElseGet(EmbeddedMongo::startEmbedded);
    }

    private static String startEmbedded() {
        TransitionWalker.ReachedState<RunningMongodProcess> running =
                Mongod.instance().start(Version.Main.V8_0);
        return "mongodb://" + running.current().getServerAddress().getHost()
                + ":" + running.current().getServerAddress().getPort();
    }
}
