package org.Cry_Legende.sHMails;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Chaque texte et chaque bouton cités par le code existent dans les fichiers du jar. */
class TextesTest {

    private static final YamlConfiguration CONFIG = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
    private static final YamlConfiguration MESSAGES = YamlConfiguration.loadConfiguration(new File("src/main/resources/messages.yml"));

    private static Set<String> cited(String... patterns) throws IOException {
        Set<String> found = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java/org/Cry_Legende/sHMails"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String code = Files.readString(file);
                for (String pattern : patterns) {
                    Matcher matcher = Pattern.compile(pattern).matcher(code);
                    while (matcher.find()) found.add(matcher.group(1));
                }
            }
        }
        return found;
    }

    @Test
    void everyMessageExists() throws IOException {
        Set<String> keys = cited("(?:send|refuse|fail)\\(\\w+, \"([a-z_]+)\"", "getRawMessage\\(\"([a-z_]+)\"", "\\? \"([a-z]+_[a-z_]*[a-z])\" : \"",
            "BY_RECIPIENT \\? \"([a-z_]+)\"", ": \"([a-z]+_[a-z_]+)\",", "\\}, \"([a-z_]+)\"[,)]", ", \"([a-z_]+_enter_mode)\"");
        assertTrue(keys.size() > 35, keys.toString());
        for (String key : keys) {
            assertNotNull(MESSAGES.getString(key), "messages.yml : " + key);
        }
        for (String word : cited("count\\(\"([a-z]+)\"")) {
            assertNotNull(MESSAGES.getString("words." + word + ".one"), word);
            assertNotNull(MESSAGES.getString("words." + word + ".many"), word);
        }
    }

    @Test
    void everyButtonIsComplete() throws IOException {
        for (String path : cited("button\\(menu, \"(gui[a-z_.]+)\"")) {
            for (String key : new String[]{".material", ".name"}) {
                assertNotNull(CONFIG.getString(path + key), "config.yml : " + path + key);
            }
            assertTrue(CONFIG.isInt(path + ".slot"), "config.yml : " + path + ".slot");
            assertTrue(CONFIG.isList(path + ".lore"), "config.yml : " + path + ".lore");
        }
        for (String path : cited("\"(gui\\.[a-z_.]+[a-z])\"")) {
            assertTrue(CONFIG.contains(path) || CONFIG.isConfigurationSection(path), "config.yml : " + path);
        }
        for (String sound : cited("playSound\\(\\w+, \"([a-z_]+)\"")) {
            assertNotNull(CONFIG.getString("sounds." + sound), "config.yml : sounds." + sound);
        }
    }

    @Test
    void everyWindowTextExists() {
        for (String key : new String[]{"message-vide", "reponse.titre", "reponse.corps", "reponse.champ", "reponse.envoyer", "reponse.archiver",
            "reponse.signaler", "reponse.fermer", "archive.titre", "archive.corps", "archive.remettre", "archive.retour",
            "ecrire.titres.joueur", "ecrire.titres.ile", "ecrire.titres.pseudo", "ecrire.champ-joueur", "ecrire.champ-objet", "ecrire.champ",
            "ecrire.envoyer", "ecrire.annuler", "signaler.titre", "signaler.corps", "signaler.confirmer", "signaler.annuler",
            "erreurs.vide", "erreurs.trop-long", "erreurs.caracteres", "erreurs.trop-vite", "erreurs.joueur", "erreurs.soi-meme"}) {
            assertTrue(CONFIG.contains("dialogues." + key), key);
        }
    }

    /** Aucun message oublié : tout texte de messages.yml est cité quelque part dans le code. */
    @Test
    void noMessageIsUnused() throws IOException {
        Set<String> cited = cited("\"([a-z_]+)\"");
        Set<String> unused = new TreeSet<>(MESSAGES.getKeys(false));
        unused.removeAll(cited);
        unused.remove("words");
        assertEquals(Set.of(), unused);
    }
}
