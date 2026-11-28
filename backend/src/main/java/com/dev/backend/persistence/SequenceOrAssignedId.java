package com.dev.backend.persistence;

import org.hibernate.annotations.IdGeneratorType;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks an id that the database sequence assigns when it is left empty, while an id set by hand
 * (seed data, tests) is kept. See {@link SequenceOrAssignedIdGenerator}.
 */
@IdGeneratorType(SequenceOrAssignedIdGenerator.class)
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD})
public @interface SequenceOrAssignedId {
    /** Name of the database sequence (or sequence table on MySQL) that hands out new ids. */
    String sequenceName();
}
