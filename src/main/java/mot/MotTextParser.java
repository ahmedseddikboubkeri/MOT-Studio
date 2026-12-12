package mot;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


public final class MotTextParser {

    public enum Mode {
        AUTO("Détection automatique"),
        STRUCTURED("Syntaxe structurée MOT");

        public final String label;
        Mode(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    public static final class ParsedNode {
        public final String id;
        public final Knowledge.Type type;
        public String name;
        public String description = "";
        public String note = "";
        public String ownerId; // null = niveau principal
        public double x;
        public double y;

        ParsedNode(String id, Knowledge.Type type, String name, String ownerId) {
            this.id = id;
            this.type = type;
            this.name = name;
            this.ownerId = ownerId;
        }
    }

    public static final class ParsedRelation {
        public final String sourceId;
        public final String targetId;
        public final Relation.Type type;

        ParsedRelation(String sourceId, String targetId, Relation.Type type) {
            this.sourceId = sourceId;
            this.targetId = targetId;
            this.type = type;
        }
    }

    public static final class ParseResult {
        public final Mode detectedMode;
        public final List<ParsedNode> nodes = new ArrayList<ParsedNode>();
        public final List<ParsedRelation> relations = new ArrayList<ParsedRelation>();
        public final List<String> warnings = new ArrayList<String>();
        public final List<String> infos = new ArrayList<String>();

        ParseResult(Mode detectedMode) {
            this.detectedMode = detectedMode;
        }

        public int levelCount() {
            Set<String> owners = new HashSet<String>();
            owners.add("");
            for (ParsedNode n : nodes) {
                owners.add(n.ownerId == null ? "" : n.ownerId);
            }
            return owners.size();
        }
    }

    private MotTextParser() {}

    public static ParseResult parse(String text, Mode requestedMode) {
        if (text == null || text.trim().isEmpty()) {
            ParseResult empty = new ParseResult(Mode.AUTO );
            empty.warnings.add("Le texte est vide.");
            return empty;
        }

        Mode mode = requestedMode == Mode.AUTO ? detectMode(text) : requestedMode;
        ParseResult res = new ParseResult(mode);

        if (mode == Mode.STRUCTURED) {
            parseStructured(text, res);
        } else {
            parseNatural(text, res);
        }

        validateAndCheckIsolated(res);
        layoutAllLevels(res);
        return res;
    }

    /** Applique le résultat analysé dans un {@link MotModel} (au niveau {@code baseOwner}). */
    public static void applyToModel(ParseResult res, MotModel model, Knowledge baseOwner) {
        Map<String, Knowledge> created = new HashMap<String, Knowledge>();
        // Créer d'abord les nœuds dont le parent existe ou est null (tri topologique simple par passes)
        List<ParsedNode> remaining = new ArrayList<ParsedNode>(res.nodes);
        int guard = remaining.size() + 2;
        while (!remaining.isEmpty() && guard-- > 0) {
            Iterator<ParsedNode> it = remaining.iterator();
            while (it.hasNext()) {
                ParsedNode pn = it.next();
                Knowledge owner = pn.ownerId == null ? baseOwner : created.get(pn.ownerId);
                if (pn.ownerId != null && owner == null) continue;
                Knowledge k = model.add(owner, pn.type, pn.name, pn.x, pn.y);
                if (!MotModel.blank(pn.description)) k.description.set(pn.description);
                if (!MotModel.blank(pn.note)) k.note.set(pn.note);
                created.put(pn.id, k);
                it.remove();
            }
        }
        // Fallback si un parent n'a pas été résolu
        for (ParsedNode pn : remaining) {
            Knowledge k = model.add(baseOwner, pn.type, pn.name, pn.x, pn.y);
            if (!MotModel.blank(pn.description)) k.description.set(pn.description);
            if (!MotModel.blank(pn.note)) k.note.set(pn.note);
            created.put(pn.id, k);
        }

        for (ParsedRelation pr : res.relations) {
            Knowledge s = created.get(pr.sourceId);
            Knowledge t = created.get(pr.targetId);
            if (s != null && t != null) {
                model.addRelation(s, t, pr.type);
            }
        }
    }

    // ==================== Détection de mode ====================

    public static Mode detectMode(String text) {
        String[] lines = text.split("\\r?\\n");
        int nonEmpty = 0;
        int structuredHits = 0;
        Pattern tagPat = Pattern.compile("^\\s*(?:[-*>]\\s*)?(?:\\[(?:C|P|R|FC|FP|FR)\\]|(?:Concept|Proc[ée]dure|Principe|Fait|Trace|R[èe]gle\\s+appliqu[ée]e)\\s*:)", Pattern.CASE_INSENSITIVE);
        Pattern relPat = Pattern.compile("-->|--\\s*(?:C|S|P|I/P|IP|R|I)\\s*-->", Pattern.CASE_INSENSITIVE);
        Pattern lvlPat = Pattern.compile("^\\s*(?:==.*==|(?:Sous-mod[èe]le|Niveau)\\s*:)", Pattern.CASE_INSENSITIVE);

        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            nonEmpty++;
            if (tagPat.matcher(t).find() || relPat.matcher(t).find() || lvlPat.matcher(t).find()) {
                structuredHits++;
            }
        }
        if (structuredHits >= 2 || (nonEmpty > 0 && structuredHits * 100 / nonEmpty >= 40)) {
            return Mode.STRUCTURED;
        }
        return Mode.AUTO;
    }

    // ==================== Mode 1 : Syntaxe structurée ====================

    private static final Pattern LEVEL_HEADER = Pattern.compile(
            "^==\\s*Niveau\\s+\\d+\\s*:\\s*(.+?)\\s*==$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SUBMODEL_PREFIX = Pattern.compile(
            "^(?:Sous-mod[èe]le|Niveau)\\s*:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern NODE_BRACKET = Pattern.compile(
            "^\\[(C|P|R|FC|FP|FR)\\]\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern NODE_LABEL = Pattern.compile(
            "^(?:[-•*]\\s*)?(Concept\\s+factuel(?:\\s*\\(Fait\\))?|Proc[ée]dure\\s+factuelle(?:\\s*\\(Trace\\))?|Principe\\s+factuel(?:\\s*\\([^)]*\\))?|Concept|Proc[ée]dure|Procedure|Principe|Fait|Trace|R[èe]gle\\s+appliqu[ée]e)\\s*:\\s*(.+)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern REL_LINE = Pattern.compile(
            "^(?:>\\s*)?(.+?)\\s*--\\s*(C|S|P|I/P|IP|R|I)\\s*-->\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern REL_SHORT = Pattern.compile(
            "^(?:>\\s*)?(.+?)\\s*->\\s*(.+)$");

    private static void parseStructured(String text, ParseResult res) {
        Map<String, ParsedNode> byLevelAndName = new HashMap<String, ParsedNode>();
        String currentOwnerId = null;
        ParsedNode lastNode = null;
        int[] seq = new int[]{0};

        String[] lines = text.split("\\r?\\n");
        for (int lineIdx = 0; lineIdx < lines.length; lineIdx++) {
            String raw = lines[lineIdx];
            String t = raw.trim();
            if (t.isEmpty() || t.startsWith("#") || t.startsWith("//") || t.equalsIgnoreCase("MODÈLE MOT") || t.equalsIgnoreCase("MODELE MOT")) {
                continue;
            }

            // Note rattachée au nœud précédent
            if (t.toLowerCase(Locale.ROOT).startsWith("note :") || t.toLowerCase(Locale.ROOT).startsWith("note:")) {
                if (lastNode != null) {
                    String noteTxt = t.substring(t.indexOf(':') + 1).trim();
                    lastNode.note = lastNode.note.isEmpty() ? noteTxt : lastNode.note + "\n" + noteTxt;
                }
                continue;
            }

            // En-tête de niveau (format MotModel.describe() ou simplifié)
            Matcher lm = LEVEL_HEADER.matcher(t);
            if (lm.find()) {
                String lvl = lm.group(1).trim();
                if (lvl.toLowerCase(Locale.ROOT).contains("modèle principal") || lvl.toLowerCase(Locale.ROOT).contains("modele principal")) {
                    currentOwnerId = null;
                } else {
                    String ownerName = extractQuotedName(lvl);
                    currentOwnerId = resolveOwnerByName(res, ownerName, byLevelAndName, seq);
                }
                lastNode = null;
                continue;
            }
            Matcher sm = SUBMODEL_PREFIX.matcher(t);
            if (sm.find()) {
                String ownerName = sm.group(1).trim();
                if (ownerName.equalsIgnoreCase("principal") || ownerName.equalsIgnoreCase("racine")) {
                    currentOwnerId = null;
                } else {
                    currentOwnerId = resolveOwnerByName(res, ownerName, byLevelAndName, seq);
                }
                lastNode = null;
                continue;
            }
            if (t.equalsIgnoreCase("fin sous-modèle") || t.equalsIgnoreCase("fin sous-modele")) {
                if (currentOwnerId != null) {
                    ParsedNode ownerNode = findById(res, currentOwnerId);
                    currentOwnerId = ownerNode != null ? ownerNode.ownerId : null;
                }
                lastNode = null;
                continue;
            }

            // Relation explicite : Source --TYPE--> Cible
            Matcher rm = REL_LINE.matcher(t);
            if (rm.find()) {
                String srcRaw = cleanEntityName(rm.group(1));
                Relation.Type relType = parseRelType(rm.group(2));
                String tgtRaw = cleanEntityName(rm.group(3));

                Knowledge.Type[] inferred = inferTypesForRelation(relType);
                ParsedNode src = getOrCreateNode(res, byLevelAndName, currentOwnerId, srcRaw, inferred[0], seq, false);
                ParsedNode tgt = getOrCreateNode(res, byLevelAndName, currentOwnerId, tgtRaw, inferred[1], seq, false);

                // Si instanciation I et la cible vient d'être créée génériquement, ajuster son type factuel
                if (relType == Relation.Type.I && !tgt.type.factual) {
                    Knowledge.Type ft = factualOf(src.type);
                    if (ft != null && !hasExplicitType(byLevelAndName, currentOwnerId, tgt.name)) {
                        ParsedNode updated = replaceNodeType(res, byLevelAndName, tgt, ft);
                        tgt = updated;
                    }
                }
                addCheckedRelation(res, src, tgt, relType, lineIdx + 1);
                lastNode = null;
                continue;
            }

            // Déclaration de nœud [C] / [P] / [R] ...
            Matcher bm = NODE_BRACKET.matcher(t);
            if (bm.find()) {
                Knowledge.Type kt = parseBracketType(bm.group(1));
                ParsedNode n = parseNodePayload(res, byLevelAndName, currentOwnerId, kt, bm.group(2), seq);
                lastNode = n;
                continue;
            }

            // Déclaration de nœud Concept : ... / Procédure : ...
            Matcher nm = NODE_LABEL.matcher(t);
            if (nm.find()) {
                Knowledge.Type kt = parseLabelType(nm.group(1));
                ParsedNode n = parseNodePayload(res, byLevelAndName, currentOwnerId, kt, nm.group(2), seq);
                lastNode = n;
                continue;
            }

            // Relation courte A -> B (infère P ou I/P)
            Matcher rsm = REL_SHORT.matcher(t);
            if (rsm.find()) {
                String srcRaw = cleanEntityName(rsm.group(1));
                String tgtRaw = cleanEntityName(rsm.group(2));
                ParsedNode src = getOrCreateNode(res, byLevelAndName, currentOwnerId, srcRaw, Knowledge.Type.PROCEDURE, seq, false);
                ParsedNode tgt = getOrCreateNode(res, byLevelAndName, currentOwnerId, tgtRaw, Knowledge.Type.PROCEDURE, seq, false);
                EnumSet<Relation.Type> allowed = Rules.allowed(src.type, tgt.type);
                if (!allowed.isEmpty()) {
                    Relation.Type chosen = allowed.contains(Relation.Type.P) ? Relation.Type.P
                            : allowed.contains(Relation.Type.IP) ? Relation.Type.IP
                            : allowed.iterator().next();
                    addCheckedRelation(res, src, tgt, chosen, lineIdx + 1);
                } else {
                    res.warnings.add("Ligne " + (lineIdx + 1) + " : aucune relation MOT valide entre « "
                            + src.name + " » (" + src.type.label + ") et « " + tgt.name + " » (" + tgt.type.label + ").");
                }
                lastNode = null;
                continue;
            }

            res.warnings.add("Ligne " + (lineIdx + 1) + " ignorée (format non reconnu) : " + t);
        }

        res.infos.add("Mode structuré : " + res.nodes.size() + " connaissances, "
                + res.relations.size() + " relations sur " + res.levelCount() + " niveau(x).");
    }

    private static ParsedNode parseNodePayload(ParseResult res, Map<String, ParsedNode> map,
                                               String ownerId, Knowledge.Type type, String payload, int[] seq) {
        String name = payload.trim();
        String desc = "";
        String note = "";

        if (name.contains("|")) {
            String[] parts = name.split("\\|", -1);
            name = parts[0].trim();
            if (parts.length > 1) desc = parts[1].trim();
            if (parts.length > 2) note = parts[2].trim();
        } else if (name.endsWith(")") && name.contains("  (")) {
            int idx = name.lastIndexOf("  (");
            desc = name.substring(idx + 3, name.length() - 1).trim();
            name = name.substring(0, idx).trim();
        }

        ParsedNode n = getOrCreateNode(res, map, ownerId, name, type, seq, true);
        if (!desc.isEmpty()) n.description = desc;
        if (!note.isEmpty()) n.note = note;
        return n;
    }

    // ==================== Mode 2 : Langage naturel (Français) ====================

    private static final Pattern TITLE_PAT = Pattern.compile(
            "^(?:Processus|Mod[èe]le|Modele|Syst[èe]me|Systeme|Titre|Domaine)\\s*:\\s*(.+)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern COMP_PAT = Pattern.compile(
            "^(.+?)\\s+(?:contient|comprend|se compose de|est compos[ée]e? de|poss[èe]de|inclut)\\s+(.+)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SPEC_PAT = Pattern.compile(
            "^(.+?)\\s+(?:est un type de|est une sorte de|est une cat[ée]gorie de|h[ée]rite de)\\s+(.+)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FACT_PREFIX_PAT = Pattern.compile(
            "^(?:Exemple|Cas\\s+concret|Instance|Fait|Trace)\\s*:\\s*(.+)$",
            Pattern.CASE_INSENSITIVE);

    private static final String[] ACTION_VERBS = {
        "accueillir", "accueille", "enregistrer", "enregistre", "vérifier", "vérifie", "verifier", "verifie",
        "contrôler", "contrôle", "controler", "controle", "valider", "valide", "calculer", "calcule",
        "établir", "établit", "etablir", "etablit", "émettre", "émet", "emettre", "emet",
        "préparer", "prépare", "preparer", "prepare", "envoyer", "envoie", "recevoir", "reçoit",
        "traiter", "traite", "créer", "crée", "creer", "cree", "gérer", "gère", "gerer", "gere",
        "diagnostiquer", "diagnostique", "réparer", "répare", "reparer", "repare",
        "examiner", "examine", "trier", "trie", "analyser", "analyse", "évaluer", "évalue",
        "attribuer", "attribue", "collecter", "collecte", "recueillir", "recueille",
        "rédiger", "rédige", "rediger", "redige", "imprimer", "imprime", "archiver", "archive",
        "payer", "paie", "facturer", "facture", "livrer", "livre", "expédier", "expédie",
        "commander", "commande", "emprunter", "emprunte", "retourner", "retourne", "inscrire", "inscrit",
        "rechercher", "recherche", "confirmer", "confirme", "annuler", "annule", "planifier", "planifie",
        "effectuer", "effectue", "réaliser", "réalise", "realiser", "realise", "ouvrir", "ouvre", "fermer", "ferme"
    };

    private static final String[] OUTPUT_VERBS = {
        "établit", "établir", "etablit", "etablir", "émet", "émettre", "emet", "emettre",
        "génère", "générer", "genere", "generer", "produit", "produire", "crée", "créer", "cree", "creer",
        "rédige", "rédiger", "redige", "rediger", "délivre", "délivrer", "delivre", "delivrer",
        "fournit", "fournir", "envoie", "envoyer", "obtient", "obtenir", "attribue", "attribuer"
    };

    private static void parseNatural(String text, ParseResult res) {
        Map<String, ParsedNode> map = new HashMap<String, ParsedNode>();
        int[] seq = new int[]{0};

        List<String> clauses = splitNaturalClauses(text);
        ParsedNode rootProc = null;
        ParsedNode prevProc = null;

        for (int i = 0; i < clauses.size(); i++) {
            String clause = clauses.get(i).trim();
            if (clause.isEmpty()) continue;

            // 1. Titre de processus global
            Matcher tm = TITLE_PAT.matcher(clause);
            if (tm.find() && rootProc == null) {
                String title = capitalize(tm.group(1).trim());
                rootProc = getOrCreateNode(res, map, null, title, Knowledge.Type.PROCEDURE, seq, true);
                continue;
            }

            // 2. Cas factuel explicite
            Matcher fm = FACT_PREFIX_PAT.matcher(clause);
            if (fm.find()) {
                String factText = capitalize(fm.group(1).trim());
                Knowledge.Type ft = containsVerb(factText) ? Knowledge.Type.FACT_PROCEDURE : Knowledge.Type.FACT_CONCEPT;
                ParsedNode fn = getOrCreateNode(res, map, null, factText, ft, seq, true);
                ParsedNode match = findBestAbstractMatch(res, factText, ft.baseType());
                if (match != null) {
                    addCheckedRelation(res, match, fn, Relation.Type.I, i + 1);
                }
                continue;
            }

            // 3. Composition de concepts : "X contient A, B et C"
            Matcher cm = COMP_PAT.matcher(clause);
            if (cm.find()) {
                String parentName = cleanConceptPhrase(cm.group(1));
                ParsedNode parent = getOrCreateNode(res, map, null, parentName, Knowledge.Type.CONCEPT, seq, false);
                for (String item : splitListItems(cm.group(2))) {
                    String childName = cleanConceptPhrase(item);
                    if (!childName.isEmpty()) {
                        ParsedNode child = getOrCreateNode(res, map, null, childName, Knowledge.Type.CONCEPT, seq, false);
                        addCheckedRelation(res, parent, child, Relation.Type.C, i + 1);
                    }
                }
                continue;
            }

            // 4. Spécialisation : "X est un type de Y"
            Matcher spm = SPEC_PAT.matcher(clause);
            if (spm.find()) {
                String specName = cleanConceptPhrase(spm.group(1));
                String genName = cleanConceptPhrase(spm.group(2));
                if (!specName.isEmpty() && !genName.isEmpty()) {
                    ParsedNode spec = getOrCreateNode(res, map, null, specName, Knowledge.Type.CONCEPT, seq, false);
                    ParsedNode gen = getOrCreateNode(res, map, null, genName, Knowledge.Type.CONCEPT, seq, false);
                    addCheckedRelation(res, spec, gen, Relation.Type.S, i + 1);
                }
                continue;
            }

            // 5. Extraction d'une règle / principe intégrée ("... selon la règle : ...")
            String mainPart = clause;
            String rulePart = null;
            String[] ruleMarkers = new String[]{
                "selon la règle :", "selon la regle :", "selon le principe :",
                "en respectant la règle :", "en respectant :", "conformément à :",
                "selon la règle", "selon le principe", "conformément à", "à condition que", "si et seulement si"
            };
            String lower = clause.toLowerCase(Locale.ROOT);
            for (String mk : ruleMarkers) {
                int idx = lower.indexOf(mk);
                if (idx >= 0) {
                    mainPart = clause.substring(0, idx).trim();
                    rulePart = clause.substring(idx + mk.length()).trim();
                    if (rulePart.startsWith(":")) rulePart = rulePart.substring(1).trim();
                    break;
                }
            }

            // Phrase purement normative sans action principale
            if (mainPart.isEmpty() || (rulePart == null && isPureRuleSentence(clause))) {
                String rName = capitalize(rulePart != null ? rulePart : clause);
                ParsedNode rNode = getOrCreateNode(res, map, null, rName, Knowledge.Type.PRINCIPLE, seq, true);
                if (prevProc != null) {
                    addCheckedRelation(res, rNode, prevProc, Relation.Type.R, i + 1);
                }
                continue;
            }

            // 6. Phrase d'action (Procédure + Intrants/Produits + Règle éventuelle)
            ParsedNode stepProc = extractProcedureAndConcepts(res, map, mainPart, seq, i + 1);
            if (stepProc != null) {
                if (rootProc != null && stepProc != rootProc) {
                    addCheckedRelation(res, rootProc, stepProc, Relation.Type.C, i + 1);
                }
                if (prevProc != null && prevProc != stepProc) {
                    addCheckedRelation(res, prevProc, stepProc, Relation.Type.P, i + 1);
                }
                prevProc = stepProc;

                if (rulePart != null && !rulePart.isEmpty()) {
                    ParsedNode rNode = getOrCreateNode(res, map, null, capitalize(rulePart), Knowledge.Type.PRINCIPLE, seq, true);
                    addCheckedRelation(res, rNode, stepProc, Relation.Type.R, i + 1);
                }
            }
        }

        res.infos.add("Mode texte libre : " + res.nodes.size() + " connaissances et "
                + res.relations.size() + " relations extraites selon la grammaire MOT.");
    }

    private static ParsedNode extractProcedureAndConcepts(ParseResult res, Map<String, ParsedNode> map,
                                                          String sentence, int[] seq, int stepNum) {
        String s = sentence.trim();
        // Retirer connecteurs temporels en début de phrase
        s = s.replaceFirst("^(?:D'abord|Tout d'abord|Premièrement|Ensuite|Puis|Après|Enfin|Finalement|Enfin,|Ensuite,|Puis,)\\s*,?\\s*", "");
        if (s.isEmpty()) return null;

        String lower = s.toLowerCase(Locale.ROOT);
        int verbPos = -1;
        String foundVerb = null;
        for (String v : ACTION_VERBS) {
            Pattern vp = Pattern.compile("\\b" + Pattern.quote(v) + "\\b", Pattern.CASE_INSENSITIVE);
            Matcher m = vp.matcher(lower);
            if (m.find()) {
                if (verbPos < 0 || m.start() < verbPos) {
                    verbPos = m.start();
                    foundVerb = s.substring(m.start(), m.end());
                }
            }
        }

        if (verbPos < 0) {
            // Pas de verbe reconnu : traiter comme procédure si court, sinon concept
            String name = capitalize(s);
            return getOrCreateNode(res, map, null, name, Knowledge.Type.PROCEDURE, seq, false);
        }

        String subject = s.substring(0, verbPos).trim();
        String rest = s.substring(verbPos).trim();

        // Couper les compléments "à partir de ...", "avec ...", "pour ..."
        String actionCore = rest;
        List<String> extraInputs = new ArrayList<String>();
        String recipientConcept = null;

        Matcher fromM = Pattern.compile("\\s+(?:à partir de|à partir du|à partir de la|à partir des|avec|grâce à)\\s+(.+)$", Pattern.CASE_INSENSITIVE).matcher(actionCore);
        if (fromM.find()) {
            extraInputs.add(cleanConceptPhrase(fromM.group(1)));
            actionCore = actionCore.substring(0, fromM.start()).trim();
        }
        Matcher forM = Pattern.compile("\\s+(?:pour|destiné à|vers)\\s+(.+)$", Pattern.CASE_INSENSITIVE).matcher(actionCore);
        if (forM.find()) {
            recipientConcept = cleanConceptPhrase(forM.group(1));
            actionCore = actionCore.substring(0, forM.start()).trim();
        }

        String procName = capitalize(actionCore);
        ParsedNode proc = getOrCreateNode(res, map, null, procName, Knowledge.Type.PROCEDURE, seq, true);

        // Sujet = Intrant (Concept -> Procédure) sauf pronoms génériques (il, elle, on)
        String subjClean = cleanConceptPhrase(subject);
        if (!subjClean.isEmpty() && !isPronoun(subjClean)) {
            ParsedNode subjNode = getOrCreateNode(res, map, null, subjClean, Knowledge.Type.CONCEPT, seq, false);
            addCheckedRelation(res, subjNode, proc, Relation.Type.IP, stepNum);
        }

        // Intrants explicites ("à partir de ...")
        for (String in : extraInputs) {
            if (!in.isEmpty() && !isPronoun(in)) {
                ParsedNode inNode = getOrCreateNode(res, map, null, in, Knowledge.Type.CONCEPT, seq, false);
                addCheckedRelation(res, inNode, proc, Relation.Type.IP, stepNum);
            }
        }

        // Objet produit si verbe de production ("établit la facture", "émet un diagnostic", ...)
        if (foundVerb != null && isOutputVerb(foundVerb)) {
            String obj = actionCore.substring(foundVerb.length()).trim();
            String objClean = cleanConceptPhrase(obj);
            if (!objClean.isEmpty() && objClean.split("\\s+").length <= 5) {
                ParsedNode outNode = getOrCreateNode(res, map, null, objClean, Knowledge.Type.CONCEPT, seq, false);
                addCheckedRelation(res, proc, outNode, Relation.Type.IP, stepNum);
            }
        }

        if (recipientConcept != null && !recipientConcept.isEmpty() && !isPronoun(recipientConcept)) {
            ParsedNode recNode = getOrCreateNode(res, map, null, recipientConcept, Knowledge.Type.CONCEPT, seq, false);
            addCheckedRelation(res, proc, recNode, Relation.Type.IP, stepNum);
        }

        return proc;
    }

    // ==================== Validation & Règles MOT ====================

    private static void addCheckedRelation(ParseResult res, ParsedNode src, ParsedNode tgt,
                                           Relation.Type type, int lineNum) {
        if (src == tgt) {
            res.warnings.add("Ligne " + lineNum + " : relation réflexive ignorée sur « " + src.name + " ».");
            return;
        }
        if (!Objects.equals(src.ownerId, tgt.ownerId)) {
            res.warnings.add("Ligne " + lineNum + " : « " + src.name + " » et « " + tgt.name + " » ne sont pas au même niveau.");
            return;
        }

        if (Rules.allowed(src.type, tgt.type).contains(type)) {
            addUniqueRelation(res, src.id, tgt.id, type);
            return;
        }

        // Auto-orientation intelligente uniquement pour R (Principe -> Cible) et I (Abstrait -> Factuel)
        if ((type == Relation.Type.R || type == Relation.Type.I)
                && Rules.allowed(tgt.type, src.type).contains(type)) {
            addUniqueRelation(res, tgt.id, src.id, type);
            res.infos.add("Ligne " + lineNum + " : sens de la relation " + type.label
                    + " ajusté automatiquement (" + tgt.name + " → " + src.name + ") selon la grammaire MOT.");
            return;
        }

        res.warnings.add("Ligne " + lineNum + " : relation interdite par la grammaire MOT ("
                + src.type.label + " --" + type.label + "--> " + tgt.type.label + ") entre « "
                + src.name + " » et « " + tgt.name + " ».");
    }

    private static void addUniqueRelation(ParseResult res, String sId, String tId, Relation.Type type) {
        for (ParsedRelation r : res.relations) {
            if (r.sourceId.equals(sId) && r.targetId.equals(tId) && r.type == type) return;
        }
        res.relations.add(new ParsedRelation(sId, tId, type));
    }

    private static void validateAndCheckIsolated(ParseResult res) {
        Set<String> linked = new HashSet<String>();
        for (ParsedRelation r : res.relations) {
            linked.add(r.sourceId);
            linked.add(r.targetId);
        }
        for (ParsedNode n : res.nodes) {
            if (!linked.contains(n.id)) {
                res.warnings.add("Connaissance isolée (sans relation) : « " + n.name + " » (" + n.type.label + ").");
            }
        }
    }

    // ==================== Disposition automatique (Grille 24px) ====================

    private static void layoutAllLevels(ParseResult res) {
        Set<String> owners = new LinkedHashSet<String>();
        owners.add(null);
        for (ParsedNode n : res.nodes) {
            if (n.ownerId != null) owners.add(n.ownerId);
        }
        for (String ownerId : owners) {
            layoutLevel(res, ownerId);
        }
    }

    private static void layoutLevel(ParseResult res, String ownerId) {
        List<ParsedNode> levelNodes = new ArrayList<ParsedNode>();
        for (ParsedNode n : res.nodes) {
            if (Objects.equals(n.ownerId, ownerId)) levelNodes.add(n);
        }
        if (levelNodes.isEmpty()) return;

        List<ParsedNode> principles = new ArrayList<ParsedNode>();
        List<ParsedNode> procs = new ArrayList<ParsedNode>();
        List<ParsedNode> concepts = new ArrayList<ParsedNode>();
        List<ParsedNode> factuals = new ArrayList<ParsedNode>();

        for (ParsedNode n : levelNodes) {
            if (n.type.factual) factuals.add(n);
            else if (n.type == Knowledge.Type.PRINCIPLE) principles.add(n);
            else if (n.type == Knowledge.Type.PROCEDURE) procs.add(n);
            else concepts.add(n);
        }

        // Détecter la procédure racine (qui compose d'autres procédures sans être dans une chaîne P)
        ParsedNode headProc = null;
        if (procs.size() > 1) {
            for (ParsedNode p : procs) {
                int compChildren = 0;
                for (ParsedRelation r : res.relations) {
                    if (r.sourceId.equals(p.id) && r.type == Relation.Type.C) compChildren++;
                }
                if (compChildren >= 2) {
                    headProc = p;
                    break;
                }
            }
        }

        List<ParsedNode> flowProcs = new ArrayList<ParsedNode>(procs);
        if (headProc != null) flowProcs.remove(headProc);
        flowProcs = topoSortPrecedence(flowProcs, res.relations);

        double procY = headProc != null ? 288 : 240;
        double startX = 72;
        double stepX = 240;

        for (int i = 0; i < flowProcs.size(); i++) {
            int col = i % 5;
            int row = i / 5;
            ParsedNode p = flowProcs.get(i);
            p.x = snap(startX + col * stepX);
            p.y = snap(procY + row * 216);
        }

        if (headProc != null) {
            double centerX = flowProcs.isEmpty() ? 240
                    : (flowProcs.get(0).x + flowProcs.get(Math.min(4, flowProcs.size() - 1)).x) / 2.0;
            headProc.x = snap(centerX);
            headProc.y = snap(48);
        }

        // Principes au-dessus de leurs cibles
        int prinFallbackIdx = 0;
        Map<Double, Integer> prinSlot = new HashMap<Double, Integer>();
        for (ParsedNode pr : principles) {
            ParsedNode target = findTargetOf(pr.id, Relation.Type.R, res.relations, levelNodes);
            if (target != null && target != headProc) {
                int k = prinSlot.containsKey(target.x) ? prinSlot.get(target.x) : 0;
                prinSlot.put(target.x, k + 1);
                pr.x = snap(target.x + k * 216);
                pr.y = snap(headProc != null ? 144 : 96);
            } else {
                pr.x = snap(startX + (prinFallbackIdx++) * 240);
                pr.y = snap(headProc != null ? 144 : 96);
            }
        }

        // Concepts sous leurs procédures associées
        double maxProcY = procY;
        for (ParsedNode p : flowProcs) maxProcY = Math.max(maxProcY, p.y);
        double conceptBaseY = maxProcY + 192;

        Map<Double, Integer> conceptSlot = new HashMap<Double, Integer>();
        int orphanConceptIdx = 0;
        for (ParsedNode c : concepts) {
            ParsedNode anchor = findConnectedProcedure(c.id, res.relations, levelNodes);
            if (anchor != null && anchor != headProc) {
                int slot = conceptSlot.containsKey(anchor.x) ? conceptSlot.get(anchor.x) : 0;
                conceptSlot.put(anchor.x, slot + 1);
                double dx = (slot % 2 == 0 ? 0 : 120) - (slot > 0 ? 48 : 0);
                double dy = (slot / 2) * 96;
                c.x = snap(Math.max(48, anchor.x + 24 + dx));
                c.y = snap(conceptBaseY + dy);
            } else {
                c.x = snap(startX + (orphanConceptIdx % 5) * 216);
                c.y = snap(conceptBaseY + (orphanConceptIdx / 5) * 96);
                orphanConceptIdx++;
            }
        }

        // Résoudre les chevauchements éventuels entre nœuds abstraits
        resolveOverlaps(principles);
        resolveOverlaps(concepts);

        // Niveau factuel tout en bas (déclenche la ligne pointillée NIVEAU FACTUEL)
        double maxAbsY = conceptBaseY;
        for (ParsedNode n : levelNodes) {
            if (!n.type.factual) maxAbsY = Math.max(maxAbsY, n.y + GraphView.h(n.type));
        }
        double factY = snap(maxAbsY + 120);
        int factIdx = 0;
        for (ParsedNode f : factuals) {
            ParsedNode parent = findSourceOf(f.id, Relation.Type.I, res.relations, levelNodes);
            if (parent != null) {
                f.x = snap(parent.x);
                f.y = factY;
            } else {
                f.x = snap(startX + (factIdx++) * 240);
                f.y = factY;
            }
        }
        resolveOverlaps(factuals);
    }

    private static void resolveOverlaps(List<ParsedNode> nodes) {
        for (int i = 0; i < nodes.size(); i++) {
            for (int j = 0; j < i; j++) {
                ParsedNode a = nodes.get(j);
                ParsedNode b = nodes.get(i);
                if (Math.abs(a.x - b.x) < 168 && Math.abs(a.y - b.y) < 72) {
                    b.x = snap(a.x + 192);
                }
            }
        }
    }

    private static List<ParsedNode> topoSortPrecedence(List<ParsedNode> procs, List<ParsedRelation> rels) {
        if (procs.size() <= 1) return procs;
        Map<String, Integer> indeg = new HashMap<String, Integer>();
        Map<String, List<String>> adj = new HashMap<String, List<String>>();
        Map<String, ParsedNode> byId = new HashMap<String, ParsedNode>();
        for (ParsedNode p : procs) {
            indeg.put(p.id, 0);
            adj.put(p.id, new ArrayList<String>());
            byId.put(p.id, p);
        }
        for (ParsedRelation r : rels) {
            if (r.type == Relation.Type.P && byId.containsKey(r.sourceId) && byId.containsKey(r.targetId)) {
                adj.get(r.sourceId).add(r.targetId);
                indeg.put(r.targetId, indeg.get(r.targetId) + 1);
            }
        }
        Queue<ParsedNode> q = new ArrayDeque<ParsedNode>();
        for (ParsedNode p : procs) {
            if (indeg.get(p.id) == 0) q.add(p);
        }
        List<ParsedNode> out = new ArrayList<ParsedNode>();
        while (!q.isEmpty()) {
            ParsedNode cur = q.poll();
            out.add(cur);
            for (String nxt : adj.get(cur.id)) {
                int d = indeg.get(nxt) - 1;
                indeg.put(nxt, d);
                if (d == 0) q.add(byId.get(nxt));
            }
        }
        for (ParsedNode p : procs) {
            if (!out.contains(p)) out.add(p);
        }
        return out;
    }

    // ==================== Utilitaires ====================

    private static double snap(double v) {
        return GraphView.snap(v, true);
    }

    private static ParsedNode getOrCreateNode(ParseResult res, Map<String, ParsedNode> map,
                                              String ownerId, String name, Knowledge.Type type,
                                              int[] seq, boolean forceType) {
        String norm = normalizeKey(ownerId, name);
        ParsedNode existing = map.get(norm);
        if (existing != null) {
            if (forceType && existing.type != type) {
                return replaceNodeType(res, map, existing, type);
            }
            return existing;
        }
        String id = "N" + (++seq[0]);
        ParsedNode n = new ParsedNode(id, type, name.trim(), ownerId);
        map.put(norm, n);
        res.nodes.add(n);
        return n;
    }

    private static ParsedNode replaceNodeType(ParseResult res, Map<String, ParsedNode> map,
                                              ParsedNode old, Knowledge.Type newType) {
        ParsedNode rep = new ParsedNode(old.id, newType, old.name, old.ownerId);
        rep.description = old.description;
        rep.note = old.note;
        int idx = res.nodes.indexOf(old);
        if (idx >= 0) res.nodes.set(idx, rep);
        map.put(normalizeKey(rep.ownerId, rep.name), rep);
        return rep;
    }

    private static boolean hasExplicitType(Map<String, ParsedNode> map, String ownerId, String name) {
        return map.containsKey(normalizeKey(ownerId, name));
    }

    private static String normalizeKey(String ownerId, String name) {
        return (ownerId == null ? "" : ownerId) + "::" + name.trim().toLowerCase(Locale.ROOT);
    }

    private static String resolveOwnerByName(ParseResult res, String ownerName,
                                             Map<String, ParsedNode> map, int[] seq) {
        for (ParsedNode n : res.nodes) {
            if (n.name.equalsIgnoreCase(ownerName)) return n.id;
        }
        ParsedNode created = getOrCreateNode(res, map, null, ownerName, Knowledge.Type.PROCEDURE, seq, false);
        return created.id;
    }

    private static ParsedNode findById(ParseResult res, String id) {
        for (ParsedNode n : res.nodes) if (n.id.equals(id)) return n;
        return null;
    }

    private static ParsedNode findTargetOf(String srcId, Relation.Type t, List<ParsedRelation> rels, List<ParsedNode> nodes) {
        for (ParsedRelation r : rels) {
            if (r.sourceId.equals(srcId) && r.type == t) {
                for (ParsedNode n : nodes) if (n.id.equals(r.targetId)) return n;
            }
        }
        return null;
    }

    private static ParsedNode findSourceOf(String tgtId, Relation.Type t, List<ParsedRelation> rels, List<ParsedNode> nodes) {
        for (ParsedRelation r : rels) {
            if (r.targetId.equals(tgtId) && r.type == t) {
                for (ParsedNode n : nodes) if (n.id.equals(r.sourceId)) return n;
            }
        }
        return null;
    }

    private static ParsedNode findConnectedProcedure(String conceptId, List<ParsedRelation> rels, List<ParsedNode> nodes) {
        for (ParsedRelation r : rels) {
            if (r.type == Relation.Type.IP) {
                String other = r.sourceId.equals(conceptId) ? r.targetId
                        : r.targetId.equals(conceptId) ? r.sourceId : null;
                if (other != null) {
                    for (ParsedNode n : nodes) {
                        if (n.id.equals(other) && n.type == Knowledge.Type.PROCEDURE) return n;
                    }
                }
            }
        }
        return null;
    }

    private static String extractQuotedName(String s) {
        int a = s.indexOf('«');
        int b = s.indexOf('»');
        if (a >= 0 && b > a) return s.substring(a + 1, b).trim();
        int idx = s.toLowerCase(Locale.ROOT).indexOf(" de ");
        return idx >= 0 ? s.substring(idx + 4).trim() : s.trim();
    }

    private static String cleanEntityName(String raw) {
        return raw.replaceAll("^[-•*>\\s]+", "").trim();
    }

    private static Knowledge.Type parseBracketType(String tag) {
        String u = tag.toUpperCase(Locale.ROOT);
        if (u.equals("P")) return Knowledge.Type.PROCEDURE;
        if (u.equals("R")) return Knowledge.Type.PRINCIPLE;
        if (u.equals("FC")) return Knowledge.Type.FACT_CONCEPT;
        if (u.equals("FP")) return Knowledge.Type.FACT_PROCEDURE;
        if (u.equals("FR")) return Knowledge.Type.FACT_PRINCIPLE;
        return Knowledge.Type.CONCEPT;
    }

    private static Knowledge.Type parseLabelType(String lbl) {
        String l = lbl.toLowerCase(Locale.ROOT);
        if (l.contains("factuel") || l.equals("fait") || l.equals("trace") || l.startsWith("règle") || l.startsWith("regle")) {
            if (l.contains("proc") || l.equals("trace")) return Knowledge.Type.FACT_PROCEDURE;
            if (l.contains("princ") || l.startsWith("règle") || l.startsWith("regle")) return Knowledge.Type.FACT_PRINCIPLE;
            return Knowledge.Type.FACT_CONCEPT;
        }
        if (l.startsWith("proc")) return Knowledge.Type.PROCEDURE;
        if (l.startsWith("princ")) return Knowledge.Type.PRINCIPLE;
        return Knowledge.Type.CONCEPT;
    }

    private static Relation.Type parseRelType(String s) {
        String u = s.toUpperCase(Locale.ROOT).trim();
        if (u.equals("C")) return Relation.Type.C;
        if (u.equals("S")) return Relation.Type.S;
        if (u.equals("P")) return Relation.Type.P;
        if (u.equals("R")) return Relation.Type.R;
        if (u.equals("I")) return Relation.Type.I;
        return Relation.Type.IP;
    }

    private static Knowledge.Type[] inferTypesForRelation(Relation.Type r) {
        switch (r) {
            case C:
            case S: return new Knowledge.Type[]{Knowledge.Type.CONCEPT, Knowledge.Type.CONCEPT};
            case P: return new Knowledge.Type[]{Knowledge.Type.PROCEDURE, Knowledge.Type.PROCEDURE};
            case R: return new Knowledge.Type[]{Knowledge.Type.PRINCIPLE, Knowledge.Type.PROCEDURE};
            case I: return new Knowledge.Type[]{Knowledge.Type.CONCEPT, Knowledge.Type.FACT_CONCEPT};
            default: return new Knowledge.Type[]{Knowledge.Type.CONCEPT, Knowledge.Type.PROCEDURE};
        }
    }

    private static Knowledge.Type factualOf(Knowledge.Type t) {
        if (t == Knowledge.Type.CONCEPT) return Knowledge.Type.FACT_CONCEPT;
        if (t == Knowledge.Type.PROCEDURE) return Knowledge.Type.FACT_PROCEDURE;
        if (t == Knowledge.Type.PRINCIPLE) return Knowledge.Type.FACT_PRINCIPLE;
        return null;
    }

    private static List<String> splitNaturalClauses(String text) {
        List<String> out = new ArrayList<String>();
        for (String line : text.split("\\r?\\n")) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            t = t.replaceFirst("^(?:\\d+[.)]|[-•*])\\s*", "");
            // Ne pas découper les titres/exemples/compositions sur le point final seulement
            if (TITLE_PAT.matcher(t).find() || FACT_PREFIX_PAT.matcher(t).find()) {
                out.add(t.replaceAll("\\.+$", "").trim());
                continue;
            }
            for (String sent : t.split("(?<=[.!;])\\s+")) {
                String clean = sent.replaceAll("[.;]+$", "").trim();
                if (!clean.isEmpty()) out.add(clean);
            }
        }
        return out;
    }

    private static List<String> splitListItems(String s) {
        List<String> out = new ArrayList<String>();
        for (String part : s.split("\\s*(?:,|\\bet\\b|\\bou\\b)\\s*")) {
            String p = part.trim();
            if (!p.isEmpty()) out.add(p);
        }
        return out;
    }

    private static String cleanConceptPhrase(String raw) {
        String s = raw.trim().replaceAll("[.;,:!?]+$", "");
        s = s.replaceFirst("^(?i)(?:le|la|les|l'|un|une|des|du|de la|de l'|d'|au|aux)\\s+", "");
        s = s.replaceFirst("^(?i)(?:l'|d')", "");
        return capitalize(s.trim());
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) return "";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static boolean isPronoun(String s) {
        String l = s.toLowerCase(Locale.ROOT);
        return l.equals("il") || l.equals("elle") || l.equals("on") || l.equals("ils")
                || l.equals("elles") || l.equals("celui-ci") || l.equals("celle-ci");
    }

    private static boolean isPureRuleSentence(String s) {
        String l = s.toLowerCase(Locale.ROOT);
        return l.contains("doit") || l.contains("obligatoire") || l.contains("interdit")
                || l.contains("maximum") || l.contains("minimum") || l.startsWith("règle")
                || l.startsWith("regle") || l.startsWith("principe") || l.startsWith("si ");
    }

    private static boolean containsVerb(String s) {
        String l = s.toLowerCase(Locale.ROOT);
        for (String v : ACTION_VERBS) {
            if (l.contains(v)) return true;
        }
        return l.contains("effectué") || l.contains("enregistré") || l.contains("validé") || l.contains("remplacement");
    }

    private static boolean isOutputVerb(String v) {
        String l = v.toLowerCase(Locale.ROOT);
        for (String ov : OUTPUT_VERBS) {
            if (l.equals(ov)) return true;
        }
        return false;
    }

    private static ParsedNode findBestAbstractMatch(ParseResult res, String factName, Knowledge.Type baseType) {
        String fl = factName.toLowerCase(Locale.ROOT);
        for (ParsedNode n : res.nodes) {
            if (!n.type.factual && n.type == baseType) {
                String nl = n.name.toLowerCase(Locale.ROOT);
                if (fl.contains(nl)) return n;
            }
        }
        for (ParsedNode n : res.nodes) {
            if (!n.type.factual && n.type == baseType) return n;
        }
        return null;
    }
}
