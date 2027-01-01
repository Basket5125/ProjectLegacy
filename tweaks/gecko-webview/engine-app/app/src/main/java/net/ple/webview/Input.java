package net.ple.webview;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.CursorAnchorInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import org.mozilla.geckoview.GeckoSession;

/** The keyboard of the app typing into a page. */
final class Input implements GeckoSession.TextInputDelegate {
    private final Page page;
    private InputConnection to;

    Input(Page page, View view) {
        this.page = page;
        page.session.getTextInput().setView(view); // Never shown; Gecko only wants its context and handler.
        page.session.getTextInput().setDelegate(this);
    }

    Bundle handle(Bundle b) {
        Bundle r = new Bundle();
        String op = b.getString("ime");
        if ("create".equals(op)) {
            EditorInfo info = new EditorInfo();
            to = page.session.getTextInput().onCreateInputConnection(info);
            if (to != null) {
                r.putParcelable("info", info);
            }
            return r;
        }
        if (to == null) {
            return r;
        }
        CharSequence text = b.getCharSequence("text");
        int a = b.getInt("a");
        int c = b.getInt("b");
        boolean ok = true;
        switch (op) {
            case "before": r.putCharSequence("text", to.getTextBeforeCursor(a, c)); break;
            case "after": r.putCharSequence("text", to.getTextAfterCursor(a, c)); break;
            case "selected": r.putCharSequence("text", to.getSelectedText(a)); break;
            case "caps": r.putInt("n", to.getCursorCapsMode(a)); break;
            case "extract": r.putParcelable("extracted", to.getExtractedText(b.<ExtractedTextRequest>getParcelable("request"), a)); break;
            case "delete": ok = to.deleteSurroundingText(a, c); break;
            case "compose": ok = to.setComposingText(text, a); break;
            case "region": ok = to.setComposingRegion(a, c); break;
            case "finish": ok = to.finishComposingText(); break;
            case "commit": ok = to.commitText(text, a); break;
            case "select": ok = to.setSelection(a, c); break;
            case "action": ok = to.performEditorAction(a); break;
            case "menu": ok = to.performContextMenuAction(a); break;
            case "begin": ok = to.beginBatchEdit(); break;
            case "end": ok = to.endBatchEdit(); break;
            case "key": ok = to.sendKeyEvent(b.<KeyEvent>getParcelable("event")); break;
            default: ok = false;
        }
        r.putBoolean("ok", ok);
        return r;
    }

    private void tell(String what) {
        Bundle b = new Bundle();
        b.putString("what", what);
        page.send("keyboard", b);
    }

    @Override
    public void restartInput(GeckoSession s, int reason) {
        tell("restart");
    }

    @Override
    public void showSoftInput(GeckoSession s) {
        tell("show");
    }

    @Override
    public void hideSoftInput(GeckoSession s) {
        tell("hide");
    }

    @Override
    public void updateSelection(GeckoSession s, int start, int end, int composeStart, int composeEnd) {
        Bundle b = new Bundle();
        b.putString("what", "selection");
        b.putInt("start", start);
        b.putInt("end", end);
        b.putInt("cStart", composeStart);
        b.putInt("cEnd", composeEnd);
        page.send("keyboard", b);
    }

    @Override
    public void updateExtractedText(GeckoSession s, ExtractedTextRequest request, ExtractedText text) {
    }

    @Override
    public void updateCursorAnchorInfo(GeckoSession s, CursorAnchorInfo info) {
    }
}
