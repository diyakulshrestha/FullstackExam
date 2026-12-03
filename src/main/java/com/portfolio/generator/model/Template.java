package com.portfolio.generator.model;

import jakarta.persistence.*;

@Entity
@Table(name = "templates")
public class Template {

    @Id
    @Column(length = 50)
    private String id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, length = 500)
    private String description;

    @Column(nullable = false, length = 20)
    private String accentColor;

    @Column(nullable = false, length = 50)
    private String layoutStyle;

    @Column(length = 200)
    private String previewTagline;

    public Template() {}

    public Template(String id, String name, String description, String accentColor, String layoutStyle, String previewTagline) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.accentColor = accentColor;
        this.layoutStyle = layoutStyle;
        this.previewTagline = previewTagline;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getAccentColor() { return accentColor; }
    public void setAccentColor(String accentColor) { this.accentColor = accentColor; }

    public String getLayoutStyle() { return layoutStyle; }
    public void setLayoutStyle(String layoutStyle) { this.layoutStyle = layoutStyle; }

    public String getPreviewTagline() { return previewTagline; }
    public void setPreviewTagline(String previewTagline) { this.previewTagline = previewTagline; }
}
