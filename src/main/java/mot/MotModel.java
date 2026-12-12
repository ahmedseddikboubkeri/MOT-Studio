package mot;

import javafx.beans.Observable;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;


public class MotModel {

    public final ObservableList<Knowledge> knowledges = FXCollections.observableArrayList(
            k -> new Observable[]{k.name, k.note, k.fill, k.stroke});
    public final ObservableList<Relation> relations = FXCollections.observableArrayList();

    public final ObjectProperty<Knowledge> current = new SimpleObjectProperty<Knowledge>();

    public Knowledge add(Knowledge.Type type, String name, double x, double y) {
        return add(current.get(), type, name, x, y);
    }

    public Knowledge add(Knowledge owner, Knowledge.Type type, String name, double x, double y) {
        Knowledge k = new Knowledge(type, name, x, y);
        k.owner = owner;
        knowledges.add(k);
        return k;
    }

    public String addRelation(Knowledge s, Knowledge t, Relation.Type type) {
        if (s == t) return "Une relation doit relier deux connaissances différentes.";
        if (s.owner != t.owner) return "Les deux connaissances doivent appartenir au même niveau.";
        if (!Rules.allowed(s.type, t.type).contains(type))
            return "Relation " + type.label + " interdite entre " + s.type.label + " et " + t.type.label + ".";
        for (Relation r : relations)
            if (r.source == s && r.target == t && r.type == type) return "Cette relation existe déjà.";
        relations.add(new Relation(s, t, type));
        return null;
    }

    public boolean hasChildren(Knowledge k) {
        for (Knowledge o : knowledges) if (o.owner == k) return true;
        return false;
    }

    public List<Knowledge> path(Knowledge level) {
        LinkedList<Knowledge> p = new LinkedList<Knowledge>();
        for (Knowledge k = level; k != null; k = k.owner) p.addFirst(k);
        return p;
    }

    public String levelTitle(Knowledge owner) {
        return owner == null ? "Modèle principal" : owner.name.get();
    }

    private void collect(Knowledge k, Set<Knowledge> out) {
        out.add(k);
        for (Knowledge o : new ArrayList<Knowledge>(knowledges))
            if (o.owner == k && !out.contains(o)) collect(o, out);
    }

    public void remove(Knowledge k) {
        final Set<Knowledge> dead = new LinkedHashSet<Knowledge>();
        collect(k, dead);
        relations.removeIf(r -> dead.contains(r.source) || dead.contains(r.target));
        Knowledge cur = current.get();
        if (cur != null && dead.contains(cur)) current.set(k.owner);
        knowledges.removeAll(dead);
    }

    public void clear() {
        current.set(null);
        relations.clear();
        knowledges.clear();
    }

    // ---------- Description textuelle (tous les niveaux) ----------

    public String describe() {
        StringBuilder sb = new StringBuilder("MODÈLE MOT\n\n");
        describeLevel(null, 0, sb);
        return sb.toString();
    }

    private void describeLevel(Knowledge owner, int depth, StringBuilder sb) {
        StringBuilder ind = new StringBuilder();
        for (int i = 0; i < depth; i++) ind.append("    ");
        sb.append(ind).append(owner == null ? "== Niveau 1 : modèle principal =="
                : "== Niveau " + (depth + 1) + " : sous-modèle de « " + owner.name.get() + " » ==").append('\n');
        for (Knowledge k : knowledges) {
            if (k.owner != owner) continue;
            sb.append(ind).append("  - ").append(k.type.label).append(" : ").append(k.name.get());
            if (!blank(k.description.get())) sb.append("  (").append(k.description.get()).append(")");
            sb.append('\n');
            if (!blank(k.note.get())) sb.append(ind).append("      note : ").append(k.note.get()).append('\n');
        }
        for (Relation r : relations) {
            if (r.source.owner != owner) continue;
            sb.append(ind).append("  > ").append(r.source.name.get()).append("  --").append(r.type.label)
              .append("-->  ").append(r.target.name.get()).append('\n');
        }
        sb.append('\n');
        for (Knowledge k : knowledges)
            if (k.owner == owner && hasChildren(k)) describeLevel(k, depth + 1, sb);
    }

    // ---------- Fichier .mot (texte, separe par tabulations) ----------

    public void save(Path path) throws IOException {
        List<String> out = new ArrayList<String>();
        out.add("MOT");
        for (Knowledge k : knowledges)
            out.add(String.join("\t", "K", k.type.name(), esc(k.name.get()),
                    String.valueOf(k.x.get()), String.valueOf(k.y.get()),
                    k.fill.get(), k.stroke.get(), esc(k.description.get()), esc(k.note.get()),
                    String.valueOf(k.owner == null ? -1 : knowledges.indexOf(k.owner))));
        for (Relation r : relations)
            out.add(String.join("\t", "R", String.valueOf(knowledges.indexOf(r.source)),
                    String.valueOf(knowledges.indexOf(r.target)), r.type.name()));
        Files.write(path, out, StandardCharsets.UTF_8);
    }

    public void load(Path path) throws IOException {
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        if (lines.isEmpty() || !(lines.get(0).equals("MOT") || lines.get(0).equals("MOT1") || lines.get(0).equals("MOT2")))
            throw new IOException("Fichier MOT invalide.");
        List<Knowledge> loaded = new ArrayList<Knowledge>();
        List<Integer> owners = new ArrayList<Integer>();
        List<Relation> loadedRel = new ArrayList<Relation>();
        for (String line : lines.subList(1, lines.size())) {
            if (blank(line)) continue;
            String[] p = line.split("\t", -1);
            if (p[0].equals("K")) {
                Knowledge k = new Knowledge(Knowledge.Type.valueOf(p[1]), unesc(p[2]),
                        Double.parseDouble(p[3]), Double.parseDouble(p[4]));
                k.fill.set(p[5]); k.stroke.set(p[6]);
                k.description.set(unesc(p[7])); k.note.set(unesc(p[8]));
                owners.add(p.length > 9 ? Integer.parseInt(p[9]) : -1);
                loaded.add(k);
            } else if (p[0].equals("R")) {
                loadedRel.add(new Relation(loaded.get(Integer.parseInt(p[1])),
                        loaded.get(Integer.parseInt(p[2])), Relation.Type.valueOf(p[3])));
            }
        }
        for (int i = 0; i < loaded.size(); i++) {
            int o = owners.get(i);
            loaded.get(i).owner = o >= 0 ? loaded.get(o) : null;
        }
        clear();
        knowledges.addAll(loaded);
        relations.addAll(loadedRel);
    }

    public static boolean blank(String s) { return s == null || s.trim().isEmpty(); }

    private static String esc(String s) {
        return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "");
    }

    private static String unesc(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                sb.append(n == 't' ? '\t' : n == 'n' ? '\n' : n);
            } else sb.append(c);
        }
        return sb.toString();
    }
}
