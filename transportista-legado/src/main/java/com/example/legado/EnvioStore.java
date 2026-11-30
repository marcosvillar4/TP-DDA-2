package com.example.legado;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** "Base de datos" en memoria del legado (DAO). Indexa por referencia (idempotencia) y por codigo. */
class EnvioStore {

    private final Map<String, EnvioLegado> porReferencia = new ConcurrentHashMap<>();
    private final Map<String, EnvioLegado> porCodigo = new ConcurrentHashMap<>();

    EnvioLegado altaIdempotente(String referencia, BigDecimal tarifa) {
        return porReferencia.computeIfAbsent(referencia, ref -> {
            EnvioLegado e = new EnvioLegado();
            e.setCodigoEnvio("ENV-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase());
            e.setCodigoSeguimiento("TRK-" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
            e.setEstado("REGISTRADO");
            e.setTarifa(tarifa);
            e.setMoneda("ARS");
            porCodigo.put(e.getCodigoEnvio(), e);
            return e;
        });
    }

    Optional<EnvioLegado> buscar(String codigo) {
        return codigo == null ? Optional.empty() : Optional.ofNullable(porCodigo.get(codigo.trim()));
    }
}
