package com.springarchitect.model;

import lombok.Data;

/**
 * Represents a relationship between two classes.
 */
@Data
public class RelationshipDto {
    private String id;
    private String sourceId;
    private String targetId;
    private String type;
}