package com.example.legado;

import java.util.concurrent.Executors;

import jakarta.xml.ws.Endpoint;

/**
 * Publica el sistema "legado" del transportista como servicio SOAP standalone.
 * WSDL: http://localhost:8090/transportista/envios?wsdl
 */
public class LegadoApplication {

    public static void main(String[] args) {
        String puerto = System.getenv().getOrDefault("LEGADO_PORT", "8090");
        String url = "http://0.0.0.0:" + puerto + "/transportista/envios";

        Endpoint endpoint = Endpoint.create(new TransportistaLegadoService());
        // Pool propio: un request lento ([LENTO]) no debe bloquear a los demas.
        endpoint.setExecutor(Executors.newFixedThreadPool(8));
        endpoint.publish(url);

        System.out.println("Transportista legado SOAP publicado en " + url + "?wsdl");
    }
}
