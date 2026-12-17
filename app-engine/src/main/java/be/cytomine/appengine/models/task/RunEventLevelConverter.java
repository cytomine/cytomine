package be.cytomine.appengine.models.task;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import be.cytomine.appengine.states.RunEventLevel;

@Converter
public class RunEventLevelConverter implements AttributeConverter<RunEventLevel, String> {

    @Override
    public String convertToDatabaseColumn(RunEventLevel level) {
        return level == null ? null : level.name();
    }

    @Override
    public RunEventLevel convertToEntityAttribute(String value) {
        return value == null ? null : RunEventLevel.valueOf(value);
    }
}
