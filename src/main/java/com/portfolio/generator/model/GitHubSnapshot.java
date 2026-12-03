package com.portfolio.generator.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "github_snapshots")
public class GitHubSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String username;

    @Lob
    @Column(columnDefinition = "CLOB")
    private String profileJson;

    @Lob
    @Column(columnDefinition = "CLOB")
    private String reposJson;

    @Lob
    @Column(columnDefinition = "CLOB")
    private String languagesJson;

    @Lob
    @Column(columnDefinition = "CLOB")
    private String readmesJson;

    private int repoCount;
    private int totalStars;

    @Column(nullable = false, length = 30)
    private String source = "GITHUB_API";

    @Column(nullable = false)
    private Instant fetchedAt = Instant.now();

    @Column(nullable = false)
    private Instant expiresAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getProfileJson() { return profileJson; }
    public void setProfileJson(String profileJson) { this.profileJson = profileJson; }

    public String getReposJson() { return reposJson; }
    public void setReposJson(String reposJson) { this.reposJson = reposJson; }

    public String getLanguagesJson() { return languagesJson; }
    public void setLanguagesJson(String languagesJson) { this.languagesJson = languagesJson; }

    public String getReadmesJson() { return readmesJson; }
    public void setReadmesJson(String readmesJson) { this.readmesJson = readmesJson; }

    public int getRepoCount() { return repoCount; }
    public void setRepoCount(int repoCount) { this.repoCount = repoCount; }

    public int getTotalStars() { return totalStars; }
    public void setTotalStars(int totalStars) { this.totalStars = totalStars; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public Instant getFetchedAt() { return fetchedAt; }
    public void setFetchedAt(Instant fetchedAt) { this.fetchedAt = fetchedAt; }

    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
}
