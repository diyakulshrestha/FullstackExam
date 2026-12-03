package com.portfolio.generator.model;

import jakarta.persistence.*;

@Entity
@Table(name = "projects")
public class Project {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "portfolio_id")
    private Portfolio portfolio;

    private Long repoId;

    @Column(length = 200)
    private String repoFullName;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 1200)
    private String description;

    @Column(length = 2500)
    private String aiHighlights;

    @Column(length = 500)
    private String repoUrl;

    @Column(length = 500)
    private String homepageUrl;

    @Column(length = 80)
    private String primaryLanguage;

    @Lob
    @Column(columnDefinition = "CLOB")
    private String languagesJson = "{}";

    @Lob
    @Column(columnDefinition = "CLOB")
    private String topicsJson = "[]";

    private int stars;
    private int forks;
    private double score;

    @Lob
    @Column(columnDefinition = "CLOB")
    private String scoreBreakdownJson = "{}";

    private int displayOrder;
    private boolean hidden = false;
    private boolean featured = false;
    private boolean customProject = false;

    @Lob
    @Column(columnDefinition = "CLOB")
    private String editedFieldsJson = "[]";

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Portfolio getPortfolio() { return portfolio; }
    public void setPortfolio(Portfolio portfolio) { this.portfolio = portfolio; }

    public Long getRepoId() { return repoId; }
    public void setRepoId(Long repoId) { this.repoId = repoId; }

    public String getRepoFullName() { return repoFullName; }
    public void setRepoFullName(String repoFullName) { this.repoFullName = repoFullName; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getAiHighlights() { return aiHighlights; }
    public void setAiHighlights(String aiHighlights) { this.aiHighlights = aiHighlights; }

    public String getRepoUrl() { return repoUrl; }
    public void setRepoUrl(String repoUrl) { this.repoUrl = repoUrl; }

    public String getHomepageUrl() { return homepageUrl; }
    public void setHomepageUrl(String homepageUrl) { this.homepageUrl = homepageUrl; }

    public String getPrimaryLanguage() { return primaryLanguage; }
    public void setPrimaryLanguage(String primaryLanguage) { this.primaryLanguage = primaryLanguage; }

    public String getLanguagesJson() { return languagesJson; }
    public void setLanguagesJson(String languagesJson) { this.languagesJson = languagesJson; }

    public String getTopicsJson() { return topicsJson; }
    public void setTopicsJson(String topicsJson) { this.topicsJson = topicsJson; }

    public int getStars() { return stars; }
    public void setStars(int stars) { this.stars = stars; }

    public int getForks() { return forks; }
    public void setForks(int forks) { this.forks = forks; }

    public double getScore() { return score; }
    public void setScore(double score) { this.score = score; }

    public String getScoreBreakdownJson() { return scoreBreakdownJson; }
    public void setScoreBreakdownJson(String scoreBreakdownJson) { this.scoreBreakdownJson = scoreBreakdownJson; }

    public int getDisplayOrder() { return displayOrder; }
    public void setDisplayOrder(int displayOrder) { this.displayOrder = displayOrder; }

    public boolean isHidden() { return hidden; }
    public void setHidden(boolean hidden) { this.hidden = hidden; }

    public boolean isFeatured() { return featured; }
    public void setFeatured(boolean featured) { this.featured = featured; }

    public boolean isCustomProject() { return customProject; }
    public void setCustomProject(boolean customProject) { this.customProject = customProject; }

    public String getEditedFieldsJson() { return editedFieldsJson; }
    public void setEditedFieldsJson(String editedFieldsJson) { this.editedFieldsJson = editedFieldsJson; }
}
