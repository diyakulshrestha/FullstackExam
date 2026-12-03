package com.portfolio.generator.controller;

import com.portfolio.generator.dto.PortfolioDtos.*;
import com.portfolio.generator.model.Portfolio;
import com.portfolio.generator.repository.PortfolioRepository;
import com.portfolio.generator.repository.TemplateRepository;
import com.portfolio.generator.service.JobEventService;
import com.portfolio.generator.service.PortfolioGenerationService;
import com.portfolio.generator.service.PortfolioMapper;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class PortfolioController {

    private final PortfolioGenerationService generationService;
    private final JobEventService jobEventService;
    private final PortfolioRepository portfolioRepository;
    private final TemplateRepository templateRepository;
    private final PortfolioMapper mapper;

    public PortfolioController(
            PortfolioGenerationService generationService,
            JobEventService jobEventService,
            PortfolioRepository portfolioRepository,
            TemplateRepository templateRepository,
            PortfolioMapper mapper
    ) {
        this.generationService = generationService;
        this.jobEventService = jobEventService;
        this.portfolioRepository = portfolioRepository;
        this.templateRepository = templateRepository;
        this.mapper = mapper;
    }

    @PostMapping("/portfolios/generate")
    public ResponseEntity<GenerateJobResponse> generate(@Valid @RequestBody GenerateRequest request) {
        String jobId = UUID.randomUUID().toString();
        generationService.runGenerationJob(jobId, request);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(new GenerateJobResponse(jobId, request.username().trim(), "STARTED"));
    }

    @GetMapping(value = "/jobs/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamJobEvents(@PathVariable String id) {
        return jobEventService.subscribe(id);
    }

    @GetMapping("/jobs/{id}")
    public List<JobEventService.JobEvent> getJobEvents(@PathVariable String id) {
        return jobEventService.getHistory(id);
    }

    @GetMapping("/portfolios")
    public List<PortfolioResponse> listPortfolios() {
        return portfolioRepository.findAllByOrderByUpdatedAtDesc().stream()
                .map(mapper::toResponse)
                .toList();
    }

    @GetMapping("/portfolios/{id}")
    public PortfolioResponse getPortfolio(@PathVariable Long id) {
        Portfolio p = portfolioRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Portfolio not found: " + id));
        return mapper.toResponse(p);
    }

    @PatchMapping("/portfolios/{id}")
    public PortfolioResponse patchPortfolio(
            @PathVariable Long id,
            @Valid @RequestBody PatchPortfolioRequest request
    ) {
        return mapper.toResponse(generationService.patchPortfolio(id, request));
    }

    @PatchMapping("/portfolios/{id}/projects/{projectId}")
    public PortfolioResponse patchProject(
            @PathVariable Long id,
            @PathVariable Long projectId,
            @Valid @RequestBody PatchProjectRequest request
    ) {
        return mapper.toResponse(generationService.patchProject(id, projectId, request));
    }

    @PostMapping("/portfolios/{id}/projects")
    public ResponseEntity<PortfolioResponse> addCustomProject(
            @PathVariable Long id,
            @Valid @RequestBody CreateCustomProjectRequest request
    ) {
        Portfolio updated = generationService.addCustomProject(id, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toResponse(updated));
    }

    @DeleteMapping("/portfolios/{id}/projects/{projectId}")
    public PortfolioResponse deleteCustomProject(
            @PathVariable Long id,
            @PathVariable Long projectId
    ) {
        return mapper.toResponse(generationService.deleteCustomProject(id, projectId));
    }

    @PutMapping("/portfolios/{id}/projects/reorder")
    public PortfolioResponse reorderProjects(
            @PathVariable Long id,
            @RequestBody ReorderProjectsRequest request
    ) {
        List<Long> ids = request.projectIds() != null ? request.projectIds() : List.of();
        return mapper.toResponse(generationService.reorderProjects(id, ids));
    }

    @GetMapping("/templates")
    public List<TemplateResponse> listTemplates() {
        return templateRepository.findAll().stream()
                .map(t -> new TemplateResponse(
                        t.getId(),
                        t.getName(),
                        t.getDescription(),
                        t.getAccentColor(),
                        t.getLayoutStyle(),
                        t.getPreviewTagline()
                ))
                .toList();
    }
}
