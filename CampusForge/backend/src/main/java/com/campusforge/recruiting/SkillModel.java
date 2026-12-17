package com.campusforge.recruiting;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class SkillModel {
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}+#]+");
    private final Map<String, Map<String, Double>> centroids;
    private final Set<String> examples;

    SkillModel() throws IOException {
        var lines = new ClassPathResource("recruiting/skill-examples.tsv")
            .getContentAsString(StandardCharsets.UTF_8).lines().filter(line -> !line.isBlank()).toList();
        Map<String, Map<String, Double>> trained = new LinkedHashMap<>();
        Set<String> terms = new java.util.TreeSet<>();
        for (String line : lines) {
            String[] fields = line.split("\\t", 2);
            var group = Arrays.asList(fields[1].split("\\|"));
            terms.addAll(group);
            Map<String, Double> centroid = new LinkedHashMap<>();
            for (String example : group) {
                var tokens = tokens(example);
                double weight = 1.0 / Math.sqrt(tokens.size()) / group.size();
                tokens.forEach(token -> centroid.merge(token, weight, Double::sum));
            }
            trained.put(fields[0], centroid);
        }
        centroids = trained;
        examples = Set.copyOf(terms);
    }

    public Collection<String> examples() {
        return examples;
    }

    Set<String> areas(Collection<String> skills) {
        return skills.stream().map(this::classify).filter(area -> area != null).collect(Collectors.toSet());
    }

    private String classify(String skill) {
        Set<String> tokens = tokens(skill);
        String best = null;
        double score = 0.15;
        for (var entry : centroids.entrySet()) {
            var weights = entry.getValue();
            double norm = Math.sqrt(weights.values().stream().mapToDouble(weight -> weight * weight).sum());
            double value = tokens.stream().mapToDouble(token -> weights.getOrDefault(token, 0.0)).sum()
                / (norm * Math.sqrt(Math.max(1, tokens.size())));
            if (value > score) {
                best = entry.getKey();
                score = value;
            }
        }
        return best;
    }

    private static Set<String> tokens(String input) {
        return TOKEN.matcher(input.toLowerCase(java.util.Locale.ROOT)).results().map(match -> match.group())
            .collect(Collectors.toCollection(java.util.TreeSet::new));
    }
}
