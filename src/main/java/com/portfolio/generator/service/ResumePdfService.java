package com.portfolio.generator.service;

import com.portfolio.generator.model.Portfolio;
import com.portfolio.generator.model.Project;
import com.portfolio.generator.model.User;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Generates a single-page, ATS-friendly résumé PDF using Apache PDFBox.
 */
@Service
public class ResumePdfService {

    private static final float MARGIN = 44f;
    private static final float PAGE_WIDTH = PDRectangle.LETTER.getWidth();
    private static final float PAGE_HEIGHT = PDRectangle.LETTER.getHeight();
    private static final float CONTENT_WIDTH = PAGE_WIDTH - 2 * MARGIN;

    private final JsonHelper json;

    public ResumePdfService(JsonHelper json) {
        this.json = json;
    }

    public byte[] renderOnePageResume(Portfolio portfolio) {
        User user = portfolio.getUser();
        PDType1Font fontRegular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        PDType1Font fontBold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        PDType1Font fontOblique = new PDType1Font(Standard14Fonts.FontName.HELVETICA_OBLIQUE);

        Color accent = parseHexColor(portfolio.getTemplate().getAccentColor(), new Color(37, 99, 235));
        Color darkText = new Color(24, 24, 27);
        Color mutedText = new Color(82, 82, 91);
        Color ruleColor = new Color(228, 228, 231);

        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);

            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                float y = PAGE_HEIGHT - MARGIN;

                // Top accent bar
                cs.setNonStrokingColor(accent);
                cs.addRect(MARGIN, y - 4, CONTENT_WIDTH, 4);
                cs.fill();
                y -= 24;

                // Name
                String name = safe(user.getDisplayName(), user.getGithubUsername());
                cs.beginText();
                cs.setFont(fontBold, 20);
                cs.setNonStrokingColor(darkText);
                cs.newLineAtOffset(MARGIN, y);
                cs.showText(sanitize(name));
                cs.endText();
                y -= 18;

                // Headline
                if (portfolio.getHeadline() != null && !portfolio.getHeadline().isBlank()) {
                    List<String> headlineLines = wrapText(sanitize(portfolio.getHeadline()), fontOblique, 10.5f, CONTENT_WIDTH);
                    for (String line : headlineLines.stream().limit(2).toList()) {
                        cs.beginText();
                        cs.setFont(fontOblique, 10.5f);
                        cs.setNonStrokingColor(accent);
                        cs.newLineAtOffset(MARGIN, y);
                        cs.showText(line);
                        cs.endText();
                        y -= 13;
                    }
                }

                // Contact / Meta line
                List<String> meta = new ArrayList<>();
                meta.add("github.com/" + user.getGithubUsername());
                if (user.getLocation() != null && !user.getLocation().isBlank()) meta.add(user.getLocation());
                if (user.getCompany() != null && !user.getCompany().isBlank()) meta.add(user.getCompany());
                if (user.getBlogUrl() != null && !user.getBlogUrl().isBlank()) meta.add(user.getBlogUrl());
                meta.add("Portfolio: /u/" + portfolio.getSlug());

                cs.beginText();
                cs.setFont(fontRegular, 8.8f);
                cs.setNonStrokingColor(mutedText);
                cs.newLineAtOffset(MARGIN, y);
                cs.showText(sanitize(String.join("  |  ", meta)));
                cs.endText();
                y -= 14;

                y = drawSectionDivider(cs, y, ruleColor);

                // Summary
                if (portfolio.getSummary() != null && !portfolio.getSummary().isBlank()) {
                    y = drawSectionHeader(cs, "ENGINEERING SUMMARY", fontBold, accent, y);
                    List<String> sumLines = wrapText(sanitize(portfolio.getSummary()), fontRegular, 9.5f, CONTENT_WIDTH);
                    for (String line : sumLines.stream().limit(4).toList()) {
                        cs.beginText();
                        cs.setFont(fontRegular, 9.5f);
                        cs.setNonStrokingColor(darkText);
                        cs.newLineAtOffset(MARGIN, y);
                        cs.showText(line);
                        cs.endText();
                        y -= 12.5f;
                    }
                    y -= 6;
                }

                // Technical Skills
                List<String> skills = json.readStringList(portfolio.getSkillsJson());
                if (!skills.isEmpty()) {
                    y = drawSectionHeader(cs, "CORE LANGUAGES & STACK", fontBold, accent, y);
                    String skillLine = String.join("   •   ", skills);
                    List<String> lines = wrapText(sanitize(skillLine), fontRegular, 9.5f, CONTENT_WIDTH);
                    for (String line : lines.stream().limit(2).toList()) {
                        cs.beginText();
                        cs.setFont(fontRegular, 9.5f);
                        cs.setNonStrokingColor(darkText);
                        cs.newLineAtOffset(MARGIN, y);
                        cs.showText(line);
                        cs.endText();
                        y -= 12.5f;
                    }
                    y -= 6;
                }

                // Selected Projects (visible only, ordered by displayOrder, max 6 to guarantee single-page fit)
                List<Project> visibleProjects = portfolio.getProjects().stream()
                        .filter(pr -> !pr.isHidden())
                        .sorted(Comparator.comparingInt(Project::getDisplayOrder).thenComparingLong(Project::getId))
                        .limit(6)
                        .toList();

                y = drawSectionHeader(cs, "FEATURED OPEN-SOURCE & ENGINEERING PROJECTS", fontBold, accent, y);

                for (Project proj : visibleProjects) {
                    if (y < MARGIN + 48) {
                        break; // Strict single-page guard
                    }

                    // Project Title + Language/Stars
                    String rightMeta = buildProjectMeta(proj);
                    cs.beginText();
                    cs.setFont(fontBold, 10.5f);
                    cs.setNonStrokingColor(darkText);
                    cs.newLineAtOffset(MARGIN, y);
                    cs.showText(sanitize(proj.getTitle()));
                    cs.endText();

                    if (!rightMeta.isBlank()) {
                        float metaWidth = fontRegular.getStringWidth(sanitize(rightMeta)) / 1000f * 8.5f;
                        cs.beginText();
                        cs.setFont(fontRegular, 8.5f);
                        cs.setNonStrokingColor(mutedText);
                        cs.newLineAtOffset(PAGE_WIDTH - MARGIN - metaWidth, y);
                        cs.showText(sanitize(rightMeta));
                        cs.endText();
                    }
                    y -= 12.5f;

                    String body = (proj.getAiHighlights() != null && !proj.getAiHighlights().isBlank())
                            ? proj.getAiHighlights()
                            : safe(proj.getDescription(), "Engineering project.");

                    List<String> descLines = wrapText(sanitize(body), fontRegular, 9.0f, CONTENT_WIDTH);
                    for (String line : descLines.stream().limit(3).toList()) {
                        if (y < MARGIN + 26) break;
                        cs.beginText();
                        cs.setFont(fontRegular, 9.0f);
                        cs.setNonStrokingColor(darkText);
                        cs.newLineAtOffset(MARGIN, y);
                        cs.showText(line);
                        cs.endText();
                        y -= 11.5f;
                    }

                    if (proj.getRepoUrl() != null && !proj.getRepoUrl().isBlank() && y >= MARGIN + 20) {
                        cs.beginText();
                        cs.setFont(fontOblique, 8.2f);
                        cs.setNonStrokingColor(mutedText);
                        cs.newLineAtOffset(MARGIN, y);
                        cs.showText(sanitize(proj.getRepoUrl()));
                        cs.endText();
                        y -= 11f;
                    }
                    y -= 6;
                }

                // Footer
                cs.setStrokingColor(ruleColor);
                cs.setLineWidth(0.6f);
                cs.moveTo(MARGIN, MARGIN + 12);
                cs.lineTo(PAGE_WIDTH - MARGIN, MARGIN + 12);
                cs.stroke();

                cs.beginText();
                cs.setFont(fontRegular, 8f);
                cs.setNonStrokingColor(mutedText);
                cs.newLineAtOffset(MARGIN, MARGIN);
                cs.showText(sanitize("Generated from GitHub @" + user.getGithubUsername()
                        + "  |  Public Followers: " + user.getFollowers()
                        + "  |  Public Repos: " + user.getPublicRepos()));
                cs.endText();
            }

            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to render PDF résumé", e);
        }
    }

    private float drawSectionHeader(PDPageContentStream cs, String title, PDType1Font fontBold, Color accent, float y) throws IOException {
        cs.beginText();
        cs.setFont(fontBold, 9.5f);
        cs.setNonStrokingColor(accent);
        cs.newLineAtOffset(MARGIN, y);
        cs.showText(title);
        cs.endText();
        return y - 14f;
    }

    private float drawSectionDivider(PDPageContentStream cs, float y, Color ruleColor) throws IOException {
        cs.setStrokingColor(ruleColor);
        cs.setLineWidth(0.75f);
        cs.moveTo(MARGIN, y);
        cs.lineTo(PAGE_WIDTH - MARGIN, y);
        cs.stroke();
        return y - 14f;
    }

    private String buildProjectMeta(Project proj) {
        List<String> parts = new ArrayList<>();
        if (proj.getPrimaryLanguage() != null && !proj.getPrimaryLanguage().isBlank()) {
            parts.add(proj.getPrimaryLanguage());
        }
        if (!proj.isCustomProject()) {
            parts.add(proj.getStars() + " stars");
            parts.add(proj.getForks() + " forks");
        } else {
            parts.add("Custom Project");
        }
        return String.join("  |  ", parts);
    }

    private List<String> wrapText(String text, PDType1Font font, float fontSize, float maxWidth) throws IOException {
        List<String> lines = new ArrayList<>();
        String[] words = text.split("\\s+");
        StringBuilder current = new StringBuilder();
        for (String word : words) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            float width = font.getStringWidth(candidate) / 1000f * fontSize;
            if (width > maxWidth && !current.isEmpty()) {
                lines.add(current.toString());
                current = new StringBuilder(word);
            } else {
                current = new StringBuilder(candidate);
            }
        }
        if (!current.isEmpty()) {
            lines.add(current.toString());
        }
        return lines;
    }

    private String sanitize(String input) {
        if (input == null) return "";
        // Strip characters outside WinAnsiEncoding so PDFBox Type1 fonts never throw
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '\n' || c == '\r' || c == '\t') {
                sb.append(' ');
            } else if (c >= 32 && c <= 255) {
                sb.append(c);
            } else if (c == '\u2014' || c == '\u2013') {
                sb.append('-');
            } else if (c == '\u2022') {
                sb.append('*');
            } else {
                sb.append(' ');
            }
        }
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    private String safe(String v, String fallback) {
        return (v != null && !v.isBlank()) ? v : fallback;
    }

    private Color parseHexColor(String hex, Color fallback) {
        try {
            if (hex != null && hex.startsWith("#") && hex.length() == 7) {
                return Color.decode(hex);
            }
        } catch (Exception ignored) {}
        return fallback;
    }
}
