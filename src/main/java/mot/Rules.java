package mot;

import java.util.*;

import static mot.Knowledge.Type.*;
import static mot.Relation.Type.*;


public final class Rules {

    private static final Map<String, EnumSet<Relation.Type>> TABLE = new HashMap<>();

    static {
        put(PROCEDURE, PROCEDURE, C, P);
        put(CONCEPT,   PROCEDURE, IP);
        put(PROCEDURE, CONCEPT,   IP);
        put(PRINCIPLE, PROCEDURE, R);
        put(CONCEPT,   CONCEPT,   C, S);
        put(PRINCIPLE, CONCEPT,   R);
        put(PRINCIPLE, PRINCIPLE, R);
        put(PROCEDURE, PRINCIPLE, IP);

        put(FACT_PROCEDURE, FACT_PROCEDURE, C, P);
        put(FACT_CONCEPT,   FACT_PROCEDURE, IP);
        put(FACT_PROCEDURE, FACT_CONCEPT,   IP);
        put(FACT_PRINCIPLE, FACT_PROCEDURE, R);
        put(FACT_CONCEPT,   FACT_CONCEPT,   C, S);
        put(FACT_PRINCIPLE, FACT_CONCEPT,   R);
        put(FACT_PRINCIPLE, FACT_PRINCIPLE, R);
        put(FACT_PROCEDURE, FACT_PRINCIPLE, IP);

        put(CONCEPT,   FACT_CONCEPT,   I);
        put(PROCEDURE, FACT_PROCEDURE, I);
        put(PRINCIPLE, FACT_PRINCIPLE, I);
    }

    private Rules() {}

    private static void put(Knowledge.Type s, Knowledge.Type t, Relation.Type... types) {
        TABLE.put(key(s, t), EnumSet.copyOf(Arrays.asList(types)));
    }

    private static String key(Knowledge.Type s, Knowledge.Type t) { return s + ">" + t; }

    public static EnumSet<Relation.Type> allowed(Knowledge.Type s, Knowledge.Type t) {
        EnumSet<Relation.Type> set = TABLE.get(key(s, t));
        return set == null ? EnumSet.noneOf(Relation.Type.class) : EnumSet.copyOf(set);
    }
}
