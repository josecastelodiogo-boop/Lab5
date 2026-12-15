package org.tecsolution.service.web.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Опция аренды в JSON. Отдельный DTO нужен, потому что доменный model.Option неизменяемый
 * (final-поля, нет пустого конструктора), а Jackson требует конструктор без параметров и сеттеры.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class OptionDto {
    private String name;
    private double price;
}
