package net.ple.tweaks.gnow;

import java.io.IOException;
import java.util.List;
import net.ple.sdk.KeyValueStore;

/**
 * "Customize Google Now" (the wand). The screen asks for training data (question templates and their strings) and the
 * "closet" (the groups of questions to show, each with its current answer); a tap sends the answered question back in
 * an ActionsQuery. Here the questions are yes/no switches for the cards this tweak makes, kept in the tweak's storage.
 */
final class Training {
    /** Question template type 1: a yes/no question. */
    private static final int YES_NO = 1;
    static final long WEATHER = 1001;
    static final long NEWS = 1002;
    static final long CURRENCY = 1003;
    static final long STOCKS = 1004;
    static final long SPORTS = 1005;
    static final long PHOTOS = 1006;
    private static final long[] TEMPLATES = {WEATHER, NEWS, SPORTS, STOCKS, CURRENCY, PHOTOS};

    private Training() {
    }

    static String storageKey(long templateId) {
        return "card_" + templateId;
    }

    /** True unless the user switched the card off. */
    static boolean shown(KeyValueStore store, long templateId) {
        return !"0".equals(store.get(storageKey(templateId)));
    }

    private static String question(long id, boolean pl) {
        if (id == WEATHER) return pl ? "Pokazywać kartę pogody?" : "Show the weather card?";
        if (id == CURRENCY) return pl ? "Pokazywać kursy walut?" : "Show exchange rates?";
        if (id == STOCKS) return pl ? "Pokazywać notowania giełdowe?" : "Show stock quotes?";
        if (id == SPORTS) return pl ? "Pokazywać wyniki meczów?" : "Show match scores?";
        if (id == PHOTOS) return pl ? "Pokazywać ciekawe miejsca na zdjęcia?" : "Show photo spots nearby?";
        return pl ? "Pokazywać wiadomości?" : "Show news stories?";
    }

    /** TrainingModeDataResponse: the string dictionary, the templates and the (unchanged) configuration. */
    static Pb dataResponse(String lang) {
        boolean pl = "pl".equals(lang);
        long hash = 0x504c45L * 31 + lang.hashCode();
        Pb dictionary = new Pb().msg(1, new Pb().varint(1, hash));
        Pb templates = new Pb().msg(1, new Pb().varint(1, hash));
        for (long id : TEMPLATES) {
            String key = "ple_q_" + id;
            dictionary.msg(2, new Pb().string(1, key).string(2, question(id, pl)));
            templates.msg(2, new Pb().varint(1, id).varint(2, YES_NO).string(3, key));
        }
        return new Pb().msg(1, dictionary).msg(2, templates).msg(4, Cards.sidekickConfiguration());
    }

    /** TrainingModeClosetResponse: the groups of the 2014 screen, a question per card, with the current answers. */
    static Pb closetResponse(KeyValueStore store, String lang) {
        boolean pl = "pl".equals(lang);
        return new Pb()
                .msg(1, group(store, pl ? "Sport" : "Sports", SPORTS))
                .msg(1, group(store, pl ? "Giełda" : "Stocks", STOCKS))
                .msg(1, group(store, pl ? "Miejsca" : "Places", WEATHER, PHOTOS))
                .msg(1, group(store, pl ? "Wszystko inne" : "Everything else", NEWS, CURRENCY));
    }

    private static Pb group(KeyValueStore store, String title, long... ids) {
        Pb group = new Pb().string(1, title);
        for (long id : ids) group.msg(3, questionNode(store, id));
        return group;
    }

    /**
     * QuestionNode for one card's question with its current answer. In the closet it is a row; on an Entry
     * (field 71, trainingQuestionNode) it gives the card its menu dots, whose back side asks the same question.
     */
    static Pb questionNode(KeyValueStore store, long id) {
        // The client keys stored answers by fingerprint and drops questions without one.
        byte[] fingerprint = ("ple-card-" + id).getBytes();
        Pb q = new Pb().varint(1, id).msg(3, new Pb().bool(2, shown(store, id))).bytes(6, fingerprint);
        return new Pb().msg(1, q);
    }

    /** Stores the answers found in an ActionsQuery; returns how many were for these questions. */
    static int recordAnswers(Pb.Field actionsQuery, KeyValueStore store) throws IOException {
        int n = 0;
        for (Pb.Field action : Pb.parse(actionsQuery.data)) {
            if (action.number != 2) continue;
            Pb.Field question = Pb.first(Pb.parse(action.data), 13);
            if (question == null) continue;
            List<Pb.Field> q = Pb.parse(question.data);
            Pb.Field id = Pb.first(q, 1);
            Pb.Field answer = Pb.first(q, 3);
            if (id == null || answer == null) continue;
            Pb.Field yesNo = Pb.first(Pb.parse(answer.data), 2);
            if (yesNo == null || id.value < WEATHER || id.value > PHOTOS) continue;
            store.put(storageKey(id.value), yesNo.value != 0 ? "1" : "0");
            n++;
        }
        return n;
    }
}
