package com.orderplatform.orderservice.support;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Starts a locally installed {@code mongod} as a child process.
 *
 * <p>Used by {@link EmbeddedMongo} when a MongoDB installation is available on the machine. The
 * instance only lives as long as the test JVM.
 */
final class LocalMongo {

    private static final List<String> CANDIDATE_PATHS = List.of(
            "/usr/bin/mongod",
            "/usr/local/bin/mongod",
            "/opt/homebrew/bin/mongod",
            "/usr/local/mongodb/bin/mongod",
            "C:/Program Files/MongoDB/Server/8.0/bin/mongod.exe",
            "C:/Program Files/MongoDB/Server/7.0/bin/mongod.exe",
            "C:/Program Files/MongoDB/Server/6.0/bin/mongod.exe");

    private LocalMongo() {
    }

    /** Starts a mongod and returns its connection string, or empty when there is no binary. */
    static Optional<String> start() {
        Optional<Path> binary = findBinary();
        if (binary.isEmpty()) {
            return Optional.empty();
        }
        try {
            int port = freePort();
            Path workingDirectory = Files.createTempDirectory("order-platform-mongo");
            Path dataDirectory = Files.createDirectories(workingDirectory.resolve("db"));

            Process process = new ProcessBuilder(binary.get().toString(),
                    "--dbpath", dataDirectory.toString(),
                    "--port", String.valueOf(port),
                    "--bind_ip", "127.0.0.1",
                    "--logpath", workingDirectory.resolve("mongod.log").toString(),
                    "--logappend")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.to(workingDirectory.resolve("mongod.out").toFile()))
                    .start();
            process.getOutputStream().close();

            if (!awaitPort(port, 60, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException("The local mongod did not open port " + port);
            }
            Runtime.getRuntime().addShutdownHook(new Thread(process::destroyForcibly));
            return Optional.of("mongodb://127.0.0.1:" + port);
        } catch (IOException e) {
            throw new IllegalStateException("Could not start the local mongod", e);
        }
    }

    private static Optional<Path> findBinary() {
        String configured = System.getenv("MONGOD_BINARY");
        if (configured != null && !configured.isBlank() && Files.isExecutable(Path.of(configured))) {
            return Optional.of(Path.of(configured));
        }
        return CANDIDATE_PATHS.stream()
                .map(Path::of)
                .filter(Files::isRegularFile)
                .findFirst();
    }

    private static int freePort() throws IOException {
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static boolean awaitPort(int port, long timeout, TimeUnit unit) {
        long deadline = System.nanoTime() + unit.toNanos(timeout);
        while (System.nanoTime() < deadline) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress("127.0.0.1", port), 500);
                return true;
            } catch (IOException e) {
                try {
                    Thread.sleep(200);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return false;
    }
}
