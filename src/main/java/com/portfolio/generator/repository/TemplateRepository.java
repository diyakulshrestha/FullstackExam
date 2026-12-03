package com.portfolio.generator.repository;

import com.portfolio.generator.model.Template;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TemplateRepository extends JpaRepository<Template, String> {
}
