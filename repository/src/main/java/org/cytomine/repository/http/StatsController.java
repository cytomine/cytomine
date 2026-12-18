package org.cytomine.repository.http;

import java.time.LocalDateTime;
import java.util.Optional;

import lombok.RequiredArgsConstructor;
import org.cytomine.common.repository.http.StatsHttpContract;
import org.cytomine.common.repository.model.stat.payload.FlatStatUserTerm;
import org.cytomine.common.repository.model.stat.payload.StatPerTermAndImage;
import org.cytomine.common.repository.model.stat.payload.StatTerm;
import org.cytomine.repository.mapper.StatsMapper;
import org.cytomine.repository.persistence.TermRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.cytomine.common.repository.http.StatsHttpContract.ROOT_PATH;

@RestController
@RequestMapping(ROOT_PATH)
@RequiredArgsConstructor
public class StatsController implements StatsHttpContract {

    private final StatsMapper statsMapper;

    private final TermRepository termRepository;

    @Override
    public Page<StatTerm> findTermsByProject(
        long projectId,
        Optional<LocalDateTime> startDate,
        Optional<LocalDateTime> endDate,
        Pageable pageable
    ) {
        return termRepository.findAllByProjectForStats(
            projectId,
            startDate.orElse(null),
            endDate.orElse(null),
            pageable
        ).map(statsMapper::map);
    }

    @Override
    public Page<StatTerm> findAnnotationsPerTermByProject(
        long projectId,
        Optional<LocalDateTime> startDate,
        Optional<LocalDateTime> endDate,
        Pageable pageable
    ) {
        return termRepository.findAllAnnotationsPerTermByProjectForStats(
            projectId,
            startDate.orElse(null),
            endDate.orElse(null),
            pageable
        ).map(statsMapper::map);
    }

    @Override
    public Page<FlatStatUserTerm> findUserTermsByProject(long projectId, Pageable pageable) {
        return termRepository.findAllByUsersByProjectForStats(projectId, pageable).map(statsMapper::map);
    }

    @Override
    public Page<StatPerTermAndImage> findPerTermAndImageByProject(
        long projectId,
        Optional<LocalDateTime> startDate,
        Optional<LocalDateTime> endDate,
        Pageable pageable
    ) {
        return termRepository.findAllPerTermAndImageByProjectForStats(
            projectId,
            startDate.orElse(null),
            endDate.orElse(null),
            pageable
        ).map(statsMapper::map);
    }
}
