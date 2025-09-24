package com.springarchitect.model;

import lombok.Data;

/**
 * Represents an attribute within a class.
 */
@Data
public class AttributeDto {
    private String name;
    private String type;
}