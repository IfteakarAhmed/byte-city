package com.goldenhour;

import com.goldenhour.decide.DecisionRules;
import com.goldenhour.rules.RuleBook;
import com.goldenhour.rules.RuleLibrary;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.io.ClassPathResource;

/** The real decision.yml and the real rule library, so a wrong card or value fails a test. */
public final class TestRules {
    private static final Path LIBRARY = Path.of("..", "library");

    private TestRules() {
    }

    public static RuleBook book() {
        try {
            return RuleLibrary.read(Files.readString(LIBRARY.resolve("rule-cards.json")),
                    Files.readString(LIBRARY.resolve("documents.json")));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static DecisionRules decisionRules(Map<String, Object> changed) {
        try {
            MutablePropertySources sources = new MutablePropertySources();
            sources.addLast(new MapPropertySource("changed", changed));
            new YamlPropertySourceLoader().load("decision", new ClassPathResource("decision.yml")).forEach(sources::addLast);
            return new Binder(ConfigurationPropertySources.from(sources)).bind("decision", DecisionRules.class).get();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
