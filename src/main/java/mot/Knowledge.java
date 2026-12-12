package mot;

import javafx.beans.property.*;

public class Knowledge {

    public enum Type {
        CONCEPT("Concept", "#E4ECFF", "#3E63DD", false),
        PROCEDURE("Procédure", "#D5F5E6", "#1A936F", false),
        PRINCIPLE("Principe", "#FFE1E1", "#D64545", false),
        FACT_CONCEPT("Concept factuel (Fait)", "#FFF5B8", "#8A7B00", true),
        FACT_PROCEDURE("Procédure factuelle (Trace)", "#FFF5B8", "#8A7B00", true),
        FACT_PRINCIPLE("Principe factuel (Règle appliquée)", "#FFF5B8", "#8A7B00", true);

        public final String label, fill, stroke;
        public final boolean factual;

        Type(String label, String fill, String stroke, boolean factual) {
            this.label = label;
            this.fill = fill;
            this.stroke = stroke;
            this.factual = factual;
        }

        public Knowledge.Type baseType() {
            if (this == FACT_CONCEPT) return CONCEPT;
            if (this == FACT_PROCEDURE) return PROCEDURE;
            if (this == FACT_PRINCIPLE) return PRINCIPLE;
            return this;
        }
    }

    public final Type type;
    public Knowledge owner;
    public final StringProperty name = new SimpleStringProperty("");
    public final StringProperty description = new SimpleStringProperty("");
    public final StringProperty note = new SimpleStringProperty("");
    public final StringProperty fill = new SimpleStringProperty();
    public final StringProperty stroke = new SimpleStringProperty();
    public final DoubleProperty x = new SimpleDoubleProperty();
    public final DoubleProperty y = new SimpleDoubleProperty();

    public Knowledge(Type type, String name, double x, double y) {
        this.type = type;
        this.name.set(name);
        this.x.set(x);
        this.y.set(y);
        this.fill.set(type.fill);
        this.stroke.set(type.stroke);
    }

    @Override public String toString() { return name.get(); }
}
