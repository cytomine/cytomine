package be.cytomine.appengine.utils;

import java.io.File;

import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.dataformat.yaml.YAMLFactory;

@Slf4j
public class DescriptorHelper {
    public static JsonNode parseDescriptor(File descriptorFile) {
        ObjectMapper mapper = new ObjectMapper(new YAMLFactory());

        try {
            return mapper.readTree(descriptorFile);
        } catch (JacksonException e) {
            log.error("DescriptorHelper: failed to convert descriptor.yml to json [{}]", e.getMessage());
            throw new RuntimeException(e);
        }
    }
}
