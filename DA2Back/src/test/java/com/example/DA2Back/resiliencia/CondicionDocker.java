package com.example.DA2Back.resiliencia;

import org.testcontainers.DockerClientFactory;

/**
 * Condicion para @EnabledIf: las pruebas con contenedores se saltean (no fallan) en maquinas sin Docker.
 * Vive en una clase aparte para no disparar el arranque de los contenedores al evaluar la condicion.
 * En CI (ubuntu-latest) Docker siempre esta disponible, asi que alli corren siempre.
 */
public final class CondicionDocker {

    private CondicionDocker() {
    }

    public static boolean disponible() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }
}
