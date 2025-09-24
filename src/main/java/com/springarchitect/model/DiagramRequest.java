package com.springarchitect.model;

import lombok.Data;
import java.util.List;

/**
 * Represents the complete JSON payload of the UML diagram.
 * Jackson will automatically map the request JSON to this class.
 */
@Data
public class DiagramRequest {
    private List<UmlClassDto> classes;
    private List<RelationshipDto> relationships;
}
