package com.portfolio.generator.controller;

import com.portfolio.generator.dto.PortfolioDtos.PortfolioResponse;
import com.portfolio.generator.model.Portfolio;
import com.portfolio.generator.repository.PortfolioRepository;
import com.portfolio.generator.service.PortfolioMapper;
import com.portfolio.generator.service.ResumePdfService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import java.util.NoSuchElementException;

@Controller
public class PublicController {

    private final PortfolioRepository portfolioRepository;
    private final PortfolioMapper mapper;
    private final ResumePdfService resumePdfService;

    public PublicController(
            PortfolioRepository portfolioRepository,
            PortfolioMapper mapper,
            ResumePdfService resumePdfService
    ) {
        this.portfolioRepository = portfolioRepository;
        this.mapper = mapper;
        this.resumePdfService = resumePdfService;
    }

    @GetMapping("/api/public/portfolios/{slug}")
    @ResponseBody
    public PortfolioResponse getPublicPortfolio(
            @PathVariable String slug,
            @RequestParam(defaultValue = "false") boolean preview
    ) {
        Portfolio p = portfolioRepository.findBySlugIgnoreCase(slug)
                .orElseThrow(() -> new NoSuchElementException("Portfolio not found for slug: " + slug));
        if (!p.isPublished() && !preview) {
            throw new NoSuchElementException("Portfolio '" + slug + "' is not published yet.");
        }
        return mapper.toResponse(p);
    }

    @GetMapping(value = "/u/{slug}/resume.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    @ResponseBody
    public ResponseEntity<byte[]> downloadResume(
            @PathVariable String slug,
            @RequestParam(defaultValue = "false") boolean preview
    ) {
        Portfolio p = portfolioRepository.findBySlugIgnoreCase(slug)
                .orElseThrow(() -> new NoSuchElementException("Portfolio not found for slug: " + slug));
        if (!p.isPublished() && !preview) {
            throw new NoSuchElementException("Portfolio '" + slug + "' is not published yet.");
        }
        byte[] pdf = resumePdfService.renderOnePageResume(p);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(p.getSlug() + "-resume.pdf")
                .build());
        return ResponseEntity.ok().headers(headers).body(pdf);
    }

    @GetMapping("/u/{slug}")
    public String publicPortfolioPage(@PathVariable String slug) {
        return "forward:/index.html";
    }
}
