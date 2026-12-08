package com.example.DA2Back.resiliencia;

import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.HostConfig;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;

/**
 * MySQL y ActiveMQ REALES en contenedor, compartidos por todas las pruebas *ResilienciaIT de la JVM
 * (patron "singleton container": se arrancan una sola vez y Ryuk los elimina al terminar).
 *
 * Mismas imagenes que docker-compose.yml: mysql:8.4 y apache/activemq-classic:6.1.7.
 *
 * El puerto del broker es FIJO en el host: asi sobrevive a docker stop/start (con un puerto aleatorio
 * Docker asignaria otro al reiniciar y la app no volveria a encontrar el broker). El store del broker
 * es persistente (KahaDB, como en compose): los mensajes sobreviven a la caida.
 */
final class ContenedoresResiliencia {

    private static final String MYSQL_DB = "logired_test";
    private static final String MYSQL_USER = "logired";
    private static final String MYSQL_PASS = "logired-test-pass"; // gitleaks:allow (credencial efimera del contenedor de test)
    private static final String MYSQL_ROOT = "root-test-pass"; // gitleaks:allow (credencial efimera del contenedor de test)
    private static final int PUERTO_BROKER_INTERNO = 61616;
    private static final int PUERTO_BROKER_HOST = puertoLibre();

    static final GenericContainer<?> MYSQL = new GenericContainer<>(DockerImageName.parse("mysql:8.4"))
            .withEnv("MYSQL_DATABASE", MYSQL_DB)
            .withEnv("MYSQL_USER", MYSQL_USER)
            .withEnv("MYSQL_PASSWORD", MYSQL_PASS)
            .withEnv("MYSQL_ROOT_PASSWORD", MYSQL_ROOT)
            .withExposedPorts(3306)
            .withStartupTimeout(Duration.ofMinutes(3));

    static final GenericContainer<?> ACTIVEMQ =
            new GenericContainer<>(DockerImageName.parse("apache/activemq-classic:6.1.7"))
                    .withExposedPorts(PUERTO_BROKER_INTERNO)
                    .withCreateContainerCmdModifier(cmd -> {
                        HostConfig host = cmd.getHostConfig() != null ? cmd.getHostConfig() : new HostConfig();
                        host.withPortBindings(new PortBinding(
                                Ports.Binding.bindPort(PUERTO_BROKER_HOST), new ExposedPort(PUERTO_BROKER_INTERNO)));
                        cmd.withHostConfig(host);
                    })
                    .waitingFor(Wait.forListeningPort())
                    .withStartupTimeout(Duration.ofMinutes(2));

    static {
        MYSQL.start();
        esperarMySql();
        ACTIVEMQ.start();
    }

    private ContenedoresResiliencia() {
    }

    /** Propiedades de Spring apuntando a los contenedores. Redelivery corto para que los tests sean rapidos. */
    static void registrar(DynamicPropertyRegistry registry, int maximoReentregas) {
        registry.add("spring.datasource.url", ContenedoresResiliencia::jdbcUrl);
        registry.add("spring.datasource.username", () -> MYSQL_USER);
        registry.add("spring.datasource.password", () -> MYSQL_PASS);
        registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.MySQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
        registry.add("app.mensajeria.habilitada", () -> "true");
        registry.add("app.mensajeria.broker-embebido", () -> "false");
        registry.add("app.mensajeria.cola-pedidos-listos", () -> COLA);
        registry.add("spring.activemq.broker-url", () -> urlBroker(maximoReentregas));
    }

    static final String COLA = "resiliencia.pedidos.listos";
    static final String DLQ = "ActiveMQ.DLQ";

    static String jdbcUrl() {
        return "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(3306) + "/" + MYSQL_DB
                + "?allowPublicKeyRetrieval=true&useSSL=false&serverTimezone=UTC";
    }

    static String urlBroker(int maximoReentregas) {
        // failover: el cliente reconecta solo cuando el broker vuelve (publicador y consumidor), sin que la
        // ConnectionFactory quede con una conexion rota. "timeout" acota los envios con el broker caido:
        // fallan rapido (el publicador lo captura y el pedido queda para asignacion manual) en vez de colgarse.
        return "failover:(tcp://" + ACTIVEMQ.getHost() + ":" + PUERTO_BROKER_HOST + ")"
                + "?timeout=3000&initialReconnectDelay=200&maxReconnectDelay=2000&maxReconnectAttempts=-1"
                + "&jms.redeliveryPolicy.maximumRedeliveries=" + maximoReentregas
                + "&jms.redeliveryPolicy.initialRedeliveryDelay=200"
                + "&jms.redeliveryPolicy.redeliveryDelay=200";
    }

    // ------------------------------------------------------------- caida / recuperacion del broker

    /** docker stop del contenedor del broker (el contenedor y su store persistente se conservan). */
    static void detenerBroker() {
        ACTIVEMQ.getDockerClient().stopContainerCmd(ACTIVEMQ.getContainerId()).exec();
    }

    /** docker start del MISMO contenedor: mismo puerto y mismo store (KahaDB), como `docker compose start activemq`. */
    static void iniciarBroker() {
        ACTIVEMQ.getDockerClient().startContainerCmd(ACTIVEMQ.getContainerId()).exec();
        esperarPuerto(ACTIVEMQ.getHost(), PUERTO_BROKER_HOST, Duration.ofSeconds(90));
    }

    // ------------------------------------------------------------- esperas

    private static void esperarMySql() {
        long limite = System.nanoTime() + Duration.ofMinutes(2).toNanos();
        while (true) {
            try (Connection c = DriverManager.getConnection(jdbcUrl(), MYSQL_USER, MYSQL_PASS)) {
                if (c.isValid(2)) {
                    return;
                }
            } catch (SQLException e) {
                if (System.nanoTime() > limite) {
                    throw new IllegalStateException("MySQL no acepto conexiones a tiempo", e);
                }
            }
            dormir(1_000);
        }
    }

    private static void esperarPuerto(String host, int puerto, Duration maximo) {
        long limite = System.nanoTime() + maximo.toNanos();
        while (true) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(host, puerto), 1_000);
                return;
            } catch (IOException e) {
                if (System.nanoTime() > limite) {
                    throw new IllegalStateException("El broker no volvio a escuchar en " + host + ":" + puerto, e);
                }
                dormir(500);
            }
        }
    }

    private static int puertoLibre() {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo reservar un puerto libre", e);
        }
    }

    private static void dormir(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Espera interrumpida", e);
        }
    }
}
