package com.example.DA2Back.producto.dto;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProductoCreateDTO {

    private String sku;

    private String nombre;

    private String descripcion;

    private String categoria;

    private Long comercioId;
}
