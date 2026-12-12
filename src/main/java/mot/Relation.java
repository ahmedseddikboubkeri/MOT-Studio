package mot;

public class Relation {

    public enum Type {
        C("C", "Composition"),
        S("S", "Spécialisation"),
        P("P", "Précédence"),
        IP("I/P", "Intrant / Produit"),
        R("R", "Régulation"),
        I("I", "Instanciation");

        public final String label, title;
        Type(String label, String title) { this.label = label; this.title = title; }
        @Override public String toString() { return label + " — " + title; }
    }

    public final Knowledge source, target;
    public final Type type;

    public Relation(Knowledge source, Knowledge target, Type type) {
        this.source = source; this.target = target; this.type = type;
    }
}
