package com.example.DA2Back.resiliencia;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Configuracion comun de las pruebas de resiliencia: contexto Spring completo contra MySQL y ActiveMQ
 * reales en contenedores. Todas las subclases comparten el MISMO contexto (misma configuracion): dos
 * contextos vivos tendrian dos consumidores compitiendo por la misma cola.
 *
 * Los tests *ResilienciaIT no corren en `mvn verify` (surefire solo toma *Test): se ejecutan con
 *   mvn test -Dtest='*ResilienciaIT'        (requiere Docker; CI: job resiliencia-testcontainers)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@ActiveProfiles("test")
abstract class ResilienciaBaseIT {

    /** Reentregas del consumidor antes de mandar el mensaje a la DLQ (con 200 ms entre intentos). */
    static final int MAXIMO_REENTREGAS = 2;

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry registry) {
        ContenedoresResiliencia.registrar(registry, MAXIMO_REENTREGAS);
    }
}
