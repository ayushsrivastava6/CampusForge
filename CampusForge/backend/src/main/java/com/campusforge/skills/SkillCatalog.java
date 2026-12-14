package com.campusforge.skills;

import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SkillCatalog {
    private final JdbcClient jdbc;

    SkillCatalog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public static String normalize(String skill) {
        return skill.strip().replaceAll("(?U)\\s+", " ").toLowerCase(Locale.ROOT);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID resolve(String name) {
        jdbc.sql("""
                INSERT INTO skill (id, normalized_name) VALUES (:id, :name)
                ON CONFLICT (normalized_name) DO NOTHING
                """)
            .param("id", UUID.randomUUID())
            .param("name", name)
            .update();
        return jdbc.sql("SELECT id FROM skill WHERE normalized_name = :name")
            .param("name", name)
            .query(UUID.class)
            .single();
    }
}
