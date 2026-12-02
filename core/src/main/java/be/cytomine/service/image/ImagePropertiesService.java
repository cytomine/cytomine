package be.cytomine.service.image;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import be.cytomine.domain.image.AbstractImage;
import be.cytomine.domain.image.AbstractSlice;
import be.cytomine.repository.image.AbstractImageRepository;
import be.cytomine.repository.image.AbstractSliceRepository;
import be.cytomine.service.middleware.ImageServerService;
import be.cytomine.utils.JsonObject;

@RequiredArgsConstructor
@Service
@Transactional
@Slf4j
public class ImagePropertiesService {

    private final AbstractImageRepository abstractImageRepository;

    private final ImageServerService imageServerService;

    private final AbstractSliceRepository abstractSliceRepository;

    public void extractUseful(AbstractImage image) {
        extractUseful(image, false);
    }

    public void extractUseful(AbstractImage image, boolean deep) {

        try {
            Map<String, Object> properties = imageServerService.properties(image);
            Map<String, Object> imageProperties = (Map<String, Object>) properties.getOrDefault("image", Map.of());
            JsonObject imagePropertiesObject = new JsonObject(imageProperties);


            image.setWidth(imagePropertiesObject.getJSONAttrInteger("width"));
            image.setHeight(imagePropertiesObject.getJSONAttrInteger("height"));
            image.setDepth(imagePropertiesObject.getJSONAttrInteger("depth"));
            image.setDuration(imagePropertiesObject.getJSONAttrInteger("duration"));

            image.setChannels(imagePropertiesObject.getJSONAttrInteger("n_concrete_channels"));
            image.setSamplePerPixel(imagePropertiesObject.getJSONAttrInteger("n_samples"));

            image.setPhysicalSizeX(imagePropertiesObject.getJSONAttrDouble("physical_size_x"));
            image.setPhysicalSizeY(imagePropertiesObject.getJSONAttrDouble("physical_size_y"));
            image.setPhysicalSizeZ(imagePropertiesObject.getJSONAttrDouble("physical_size_z"));

            image.setFps(imagePropertiesObject.getJSONAttrDouble("frame_rate"));

            Map<String, Object> instrument = ((Map<String, Object>) properties.getOrDefault("instrument", Map.of()));
            Map<String, Object> objective = ((Map<String, Object>) instrument.getOrDefault("objective", Map.of()));
            Number nominalMagnification = (Number) objective.get("nominal_magnification");

            image.setMagnification(nominalMagnification == null ? null : nominalMagnification.intValue());
            image.setBitPerSample(imagePropertiesObject.getJSONAttrInteger("bits", 8));
            image.setTileSize(256);  // [PIMS] At this stage, we only support normalized-tiles.

            abstractImageRepository.save(image);

            if (deep) {
                Integer samplePerPixel = image.getSamplePerPixel();
                Optional<Integer> apparentChannels = image.getApparentChannels();
                if (samplePerPixel == null || samplePerPixel < 1 || apparentChannels.isEmpty()) {
                    log.warn("Cannot extract channel details for image {}: sample per pixel is unknown", image.getId());
                    return;
                }
                List<Map<String, Object>> channels = (List<Map<String, Object>>) properties.getOrDefault(
                    "channels",
                    List.of()
                );
                int nbApparentChannels = apparentChannels.get();
                for (int i = 0; i < nbApparentChannels; i += samplePerPixel) {
                    Map<String, Object> channel = channels.get(i);
                    Number channelIndex = (Number) channel.get("index");
                    int index = Math.floorDiv(channelIndex.intValue(), image.getSamplePerPixel());
                    String name = (String) channel.get("suggested_name");
                    String color = (String) channel.get("color");
                    if (samplePerPixel != 1) {
                        color = null;

                        List<String> parts = new ArrayList<>();
                        for (int j = 0; j < samplePerPixel; j++) {
                            parts.add((String) channels.get(i + j).get("suggested_name"));
                        }
                        name = parts.stream().distinct().collect(Collectors.joining("|"));
                    }
                    List<AbstractSlice> slices = abstractSliceRepository.findAllByImageAndChannel(image, index)
                        .stream().filter(x -> Objects.equals(x.getChannel(), channel.get("index"))).toList();
                    for (AbstractSlice slice : slices) {
                        slice.setChannelName(name);
                        slice.setChannelColor(color);
                    }
                    abstractSliceRepository.saveAll(slices);
                }
            }
        } catch (Exception e) {
            log.error("Error when extracting metadata", e);
        }
    }

    public void regenerate(AbstractImage image, boolean deep) {
        extractUseful(image, deep);
    }
}
