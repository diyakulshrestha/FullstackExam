package com.portfolio.generator.service;

import com.portfolio.generator.dto.PortfolioDtos.*;
import com.portfolio.generator.model.Portfolio;
import com.portfolio.generator.repository.PortfolioRepository;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1",
        "app.github.allow-offline-demo=true"
})
class PortfolioDemoChecklistTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JobEventService jobEventService;

    @Autowired
    private PortfolioRepository portfolioRepository;

    @Test
    void fullDemoChecklist_generateEditPublishResyncCachedAndDownloadOnePageResume() throws Exception {
        // 1. Generate portfolio for 'demo'
        MvcResult genRes = mockMvc.perform(post("/api/portfolios/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"demo","templateId":"minimal-editorial","forceRefresh":false}
                                """))
                .andExpect(status().isAccepted())
                .andReturn();

        Map<String, Object> jobBody = objectMapper.readValue(genRes.getResponse().getContentAsString(), new TypeReference<>() {});
        String jobId = String.valueOf(jobBody.get("jobId"));

        Long portfolioId = waitForCompletion(jobId);
        assertThat(portfolioId).isNotNull();

        Portfolio initial = portfolioRepository.findById(portfolioId).orElseThrow();
        assertThat(initial.getProjects()).hasSizeGreaterThanOrEqualTo(6);
        assertThat(initial.getProjects().stream().filter(p -> p.isFeatured()).count()).isEqualTo(6);

        // 2. Edit portfolio (custom slug, template switch, headline, publish)
        String customSlug = "aarav-demo-2026";
        String customHeadline = "Principal Systems Architect (Edited)";
        mockMvc.perform(patch("/api/portfolios/" + portfolioId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "%s",
                                  "templateId": "bento-noir",
                                  "published": true,
                                  "headline": "%s"
                                }
                                """.formatted(customSlug, customHeadline)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value(customSlug))
                .andExpect(jsonPath("$.published").value(true))
                .andExpect(jsonPath("$.template.id").value("bento-noir"))
                .andExpect(jsonPath("$.headline").value(customHeadline));

        // Edit first project title & highlights
        Long firstProjId = initial.getProjects().get(0).getId();
        mockMvc.perform(patch("/api/portfolios/" + portfolioId + "/projects/" + firstProjId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Pulse Gateway Enterprise","aiHighlights":"Custom edited highlight that must survive resync."}
                                """))
                .andExpect(status().isOk());

        // Add a custom project
        mockMvc.perform(post("/api/portfolios/" + portfolioId + "/projects")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Hackathon Winning Engine","description":"Custom built project","primaryLanguage":"Java"}
                                """))
                .andExpect(status().isCreated());

        // 3. Resync while cached (forceRefresh=false) and verify manual edits survive
        MvcResult resyncRes = mockMvc.perform(post("/api/portfolios/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"demo","templateId":"terminal-craft","forceRefresh":false}
                                """))
                .andExpect(status().isAccepted())
                .andReturn();

        Map<String, Object> resyncBody = objectMapper.readValue(resyncRes.getResponse().getContentAsString(), new TypeReference<>() {});
        String resyncJobId = String.valueOf(resyncBody.get("jobId"));
        waitForCompletion(resyncJobId);

        List<JobEventService.JobEvent> events = jobEventService.getHistory(resyncJobId);
        JobEventService.JobEvent completedEvent = events.stream()
                .filter(e -> "completed".equals(e.stage()))
                .findFirst()
                .orElseThrow();
        assertThat(completedEvent.data().get("cacheHit")).isEqualTo(true);

        // Verify all manual edits survived!
        MvcResult afterResync = mockMvc.perform(get("/api/public/portfolios/" + customSlug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.headline").value(customHeadline))
                .andExpect(jsonPath("$.template.id").value("bento-noir"))
                .andReturn();

        PortfolioResponse resp = objectMapper.readValue(afterResync.getResponse().getContentAsString(), PortfolioResponse.class);
        assertThat(resp.projects().stream().anyMatch(p -> "Pulse Gateway Enterprise".equals(p.title()))).isTrue();
        assertThat(resp.projects().stream().anyMatch(p -> "Hackathon Winning Engine".equals(p.title()) && p.customProject())).isTrue();

        // 4. Download 1-page PDF résumé and verify with PDFBox
        MvcResult pdfResult = mockMvc.perform(get("/u/" + customSlug + "/resume.pdf"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andReturn();

        byte[] pdfBytes = pdfResult.getResponse().getContentAsByteArray();
        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("Principal Systems Architect (Edited)");
            assertThat(text).contains("Pulse Gateway Enterprise");
        }
    }

    private Long waitForCompletion(String jobId) throws InterruptedException {
        for (int i = 0; i < 50; i++) {
            List<JobEventService.JobEvent> events = jobEventService.getHistory(jobId);
            for (JobEventService.JobEvent ev : events) {
                if ("completed".equals(ev.stage())) {
                    return ((Number) ev.data().get("portfolioId")).longValue();
                }
                if ("failed".equals(ev.stage())) {
                    throw new AssertionError("Job failed: " + ev.message());
                }
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Job did not complete in time: " + jobId);
    }
}
