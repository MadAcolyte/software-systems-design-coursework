package com.dev.backend.persistence;

import org.hibernate.MappingException;
import org.hibernate.engine.spi.SharedSessionContractImplementor;
import org.hibernate.generator.EventType;
import org.hibernate.generator.GeneratorCreationContext;
import org.hibernate.id.enhanced.SequenceStyleGenerator;

import java.util.Properties;

/**
 * Takes new ids from a database sequence, so two simultaneous inserts can never receive the same id
 * (the old {@code max(id) + 1} query could). Users and templates were created with hand-picked ids
 * before this generator existed, so the sequence starts at {@value #FIRST_GENERATED_ID}, above those
 * rows, and an id that is already set is kept instead of replaced.
 */
public class SequenceOrAssignedIdGenerator extends SequenceStyleGenerator {
    static final int FIRST_GENERATED_ID = 1000;
    private static final int ONE_ID_PER_CALL = 1;

    private final String sequenceName;

    public SequenceOrAssignedIdGenerator(SequenceOrAssignedId config) {
        this.sequenceName = config.sequenceName();
    }

    @Override
    public void configure(GeneratorCreationContext creationContext, Properties parameters) throws MappingException {
        parameters.setProperty(SEQUENCE_PARAM, sequenceName);
        parameters.setProperty(INITIAL_PARAM, String.valueOf(FIRST_GENERATED_ID));
        parameters.setProperty(INCREMENT_PARAM, String.valueOf(ONE_ID_PER_CALL));
        super.configure(creationContext, parameters);
    }

    @Override
    public boolean allowAssignedIdentifiers() {
        return true;
    }

    /** Hibernate passes an id that is already set as {@code currentValue}; only an empty id is generated. */
    @Override
    public Object generate(SharedSessionContractImplementor session, Object owner, Object currentValue,
                           EventType eventType) {
        if (currentValue != null) {
            return currentValue;
        }
        return super.generate(session, owner, currentValue, eventType);
    }
}
