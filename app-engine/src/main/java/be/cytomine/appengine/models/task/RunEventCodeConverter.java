package be.cytomine.appengine.models.task;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import be.cytomine.appengine.states.RunEventCode;

@Converter
public class RunEventCodeConverter implements AttributeConverter<RunEventCode, String> {

    @Override
    public String convertToDatabaseColumn(RunEventCode code) {
        return code == null ? null : code.name();
    }

    @Override
    public RunEventCode convertToEntityAttribute(String value) {
        return value == null ? null : RunEventCode.valueOf(value);
    }
}
