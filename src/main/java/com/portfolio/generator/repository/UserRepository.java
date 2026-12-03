package com.portfolio.generator.repository;

import com.portfolio.generator.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByGithubUsernameIgnoreCase(String githubUsername);
}
