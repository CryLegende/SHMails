package org.Cry_Legende.sHMails.manager;

import org.Cry_Legende.sHMails.model.Mail;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Stockage des mails : base SQLite ({@link DatabaseManager}) ou un fichier YAML par joueur ({@link YamlStore}). Toutes les
 * méthodes sont synchrones : elles ne sont appelées que depuis le fil de stockage du plugin ({@link StorageThread}), qui
 * les passe une par une dans l'ordre des demandes.
 */
interface MailStore {

    void insert(Mail mail) throws SQLException, IOException;

    /**
     * Tous les mails d'un joueur, boîte et archives, du plus récent au plus ancien. Une erreur remonte : une boîte illisible
     * n'est jamais vide.
     */
    List<Mail> load(UUID owner) throws SQLException, IOException;

    /** Enregistre ce que sont devenus ces mails (répondu, archivé, signalé). Leur texte ne change jamais. */
    void update(Collection<Mail> mails) throws SQLException, IOException;

    /** Mails signalés que le staff n'a pas encore lus, du plus ancien signalement au plus récent. */
    List<Mail> openReports() throws SQLException, IOException;

    /** Efface les mails archivés avant cette date (voir {@link Mail#isExpired}) et rend leur nombre. */
    int purge(long archivedBefore) throws SQLException, IOException;
}
