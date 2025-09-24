package com.springarchitect.model;

import lombok.Data;
import java.util.List;

/**
 * Represents an individual class from the diagram.
 */
@Data
public class UmlClassDto {
    private String id;
    private String name;
    private List<AttributeDto> attributes;
}