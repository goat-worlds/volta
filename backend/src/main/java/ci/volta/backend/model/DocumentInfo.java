package ci.volta.backend.model;

public class DocumentInfo {
    public String name;
    public String type;
    /**
     * Adresse du fichier déposé (/uploads/documents/…). Absente des documents
     * enregistrés avant le dépôt réel : ceux-là n'ont qu'un libellé.
     */
    public String url;

    public DocumentInfo() {
    }

    public DocumentInfo(String name, String type) {
        this.name = name;
        this.type = type;
    }
}
