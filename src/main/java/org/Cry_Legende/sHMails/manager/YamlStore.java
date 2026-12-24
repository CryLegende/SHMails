package org.Cry_Legende.sHMails.manager;

import org.Cry_Legende.sHMails.model.Mail;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/** Stockage des mails dans des fichiers : data/&lt;uuid du destinataire&gt;.yml (storage_type: yaml). */
final class YamlStore implements MailStore {

    private final File folder;
    private final Logger logger;

    YamlStore(File dataFolder, Logger logger) {
        this.folder = new File(dataFolder, "data");
        this.logger = logger;
    }

    @Override
    public void insert(Mail mail) throws IOException {
        List<Mail> mails = load(mail.getRecipientUUID());
        mails.add(mail);
        save(mail.getRecipientUUID(), mails);
    }

    @Override
    public List<Mail> load(UUID owner) throws IOException {
        File file = file(owner);
        List<Mail> mails = new ArrayList<>();
        if (!file.exists()) {
            return mails;
        }
        YamlConfiguration data = new YamlConfiguration();
        try {
            data.load(file);
        } catch (InvalidConfigurationException e) {
            throw new IOException(file.getName() + " illisible : " + e.getMessage(), e);
        }
        ConfigurationSection section = data.getConfigurationSection("mails");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                ConfigurationSection mail = section.getConfigurationSection(key);
                if (mail == null) continue;
                try {
                    mails.add(new Mail(UUID.fromString(key), UUID.fromString(mail.getString("senderUUID", "")),
                        mail.getString("senderName"), owner, mail.getString("subject"), mail.getString("message"),
                        mail.getLong("timestamp"), mail.getBoolean("island"), mail.getLong("repliedAt"),
                        mail.getLong("archivedAt"), mail.getLong("reportedAt"), mail.getLong("reportClosedAt")));
                } catch (IllegalArgumentException e) {
                    logger.warning("Failed to load mail entry (ID: " + key + ") for " + owner + " from YAML: " + e.getMessage());
                }
            }
        }
        mails.sort(Comparator.comparingLong(Mail::getTimestamp).reversed());
        return mails;
    }

    @Override
    public void update(Collection<Mail> mails) throws IOException {
        Map<UUID, List<Mail>> byOwner = new HashMap<>();
        for (Mail mail : mails) {
            byOwner.computeIfAbsent(mail.getRecipientUUID(), owner -> new ArrayList<>()).add(mail);
        }
        for (Map.Entry<UUID, List<Mail>> entry : byOwner.entrySet()) {
            List<Mail> stored = load(entry.getKey());
            for (Mail mail : entry.getValue()) {
                stored.replaceAll(old -> old.equals(mail) ? mail : old);
            }
            save(entry.getKey(), stored);
        }
    }

    @Override
    public List<Mail> openReports() throws IOException {
        List<Mail> reports = new ArrayList<>();
        for (UUID owner : owners()) {
            for (Mail mail : load(owner)) {
                if (mail.isReportOpen()) reports.add(mail);
            }
        }
        reports.sort(Comparator.comparingLong(Mail::getReportedAt));
        return reports;
    }

    @Override
    public int purge(long archivedBefore) throws IOException {
        int erased = 0;
        for (UUID owner : owners()) {
            List<Mail> mails = load(owner);
            int before = mails.size();
            if (mails.removeIf(mail -> mail.isExpired(archivedBefore))) {
                save(owner, mails);
                erased += before - mails.size();
            }
        }
        return erased;
    }

    private File file(UUID owner) {
        return new File(folder, owner + ".yml");
    }

    private List<UUID> owners() {
        List<UUID> owners = new ArrayList<>();
        String[] names = folder.list((dir, name) -> name.endsWith(".yml"));
        if (names != null) {
            for (String name : names) {
                try {
                    owners.add(UUID.fromString(name.substring(0, name.length() - ".yml".length())));
                } catch (IllegalArgumentException ignored) {
                    // pas une boîte aux lettres
                }
            }
        }
        return owners;
    }

    private void save(UUID owner, List<Mail> mails) throws IOException {
        YamlConfiguration data = new YamlConfiguration();
        for (Mail mail : mails) {
            ConfigurationSection section = data.createSection("mails." + mail.getMailId());
            section.set("senderUUID", mail.getSenderUUID().toString());
            section.set("senderName", mail.getSenderName());
            section.set("message", mail.getMessage());
            section.set("timestamp", mail.getTimestamp());
            // Écrit seulement quand il y a quelque chose à dire : un mail simple reste court
            if (!mail.getSubject().isEmpty()) section.set("subject", mail.getSubject());
            if (mail.isIsland()) section.set("island", true);
            if (mail.getRepliedAt() > 0) section.set("repliedAt", mail.getRepliedAt());
            if (mail.getArchivedAt() > 0) section.set("archivedAt", mail.getArchivedAt());
            if (mail.getReportedAt() > 0) section.set("reportedAt", mail.getReportedAt());
            if (mail.getReportClosedAt() > 0) section.set("reportClosedAt", mail.getReportClosedAt());
        }
        // Écrit à côté puis déplacé : un arrêt brutal ne laisse jamais une boîte à moitié écrite
        File part = new File(folder, owner + ".yml.tmp");
        data.save(part);
        Files.move(part.toPath(), file(owner).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
