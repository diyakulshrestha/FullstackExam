package com.portfolio.generator.config;

import com.portfolio.generator.model.Template;
import com.portfolio.generator.repository.TemplateRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class TemplateInitializer implements CommandLineRunner {

    private final TemplateRepository templateRepository;

    public TemplateInitializer(TemplateRepository templateRepository) {
        this.templateRepository = templateRepository;
    }

    @Override
    public void run(String... args) {
        List<Template> defaults = List.of(
                new Template(
                        "minimal-editorial",
                        "Minimal Editorial",
                        "Crisp Swiss-grid typography on warm ivory paper with hairline dividers and high-contrast serif headings.",
                        "#2563EB",
                        "EDITORIAL",
                        "Clean, typographic, recruiter-ready"
                ),
                new Template(
                        "bento-noir",
                        "Bento Noir",
                        "Midnight obsidian canvas with glassmorphic bento cards, language telemetry bars, and electric cyan accents.",
                        "#06B6D4",
                        "BENTO",
                        "Modern dark grid with metric cards"
                ),
                new Template(
                        "terminal-craft",
                        "Terminal Craft",
                        "Monospace-first developer showcase inspired by neo-brutalist CLI dashboards and amber-green phosphor.",
                        "#10B981",
                        "TERMINAL",
                        "Systems-engineer aesthetic with CLI flair"
                )
        );

        for (Template t : defaults) {
            if (!templateRepository.existsById(t.getId())) {
                templateRepository.save(t);
            }
        }
    }
}
