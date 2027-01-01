package net.ple.gecko;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.util.Log;
import android.widget.DatePicker;
import android.widget.TimePicker;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The fields of a page for dates and times, with Android's own dialogs. The values are written as in HTML. */
final class Dates {
    private static final int MONTH = 2;
    private static final int WEEK = 3;
    private static final int TIME = 4;
    private static final int BOTH = 5;

    private Dates() {
    }

    static void show(final Context context, final int type, String value, final Dialogs.Answer answer) {
        final Calendar at = parse(value);
        if (type == TIME) {
            time(context, at, "", answer);
            return;
        }
        final boolean[] set = {false}; // Android 4.x reports the date twice, and also when the dialog is left with Back.
        final DatePickerDialog d = new DatePickerDialog(context, null, at.get(Calendar.YEAR), at.get(Calendar.MONTH),
                at.get(Calendar.DAY_OF_MONTH));
        d.setButton(AlertDialog.BUTTON_POSITIVE, context.getText(android.R.string.ok), new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                DatePicker p = d.getDatePicker();
                p.clearFocus(); // Takes over what was typed.
                set[0] = true;
                at.set(p.getYear(), p.getMonth(), p.getDayOfMonth());
                String date = String.format(Locale.US, "%04d-%02d-%02d", p.getYear(), p.getMonth() + 1, p.getDayOfMonth());
                if (type == BOTH) {
                    time(context, at, date + "T", answer);
                } else {
                    answer.answer(true, type == MONTH ? date.substring(0, 7) : type == WEEK ? week(at) : date);
                }
            }
        });
        d.setButton(AlertDialog.BUTTON_NEGATIVE, context.getText(android.R.string.cancel), (DialogInterface.OnClickListener) null);
        d.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                if (!set[0]) {
                    answer.answer(false, null);
                }
            }
        });
        open(d, answer);
    }

    private static void time(Context context, Calendar at, final String before, final Dialogs.Answer answer) {
        final int[] chosen = {at.get(Calendar.HOUR_OF_DAY), at.get(Calendar.MINUTE)};
        final boolean[] set = {false};
        final TimePickerDialog d = new TimePickerDialog(context, new TimePickerDialog.OnTimeSetListener() {
            @Override
            public void onTimeSet(TimePicker p, int hour, int minute) {
                chosen[0] = hour;
                chosen[1] = minute;
                if (set[0]) {
                    answer.answer(true, before + String.format(Locale.US, "%02d:%02d", hour, minute));
                }
            }
        }, chosen[0], chosen[1], android.text.format.DateFormat.is24HourFormat(context)) {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                set[0] = which == BUTTON_POSITIVE;
                super.onClick(dialog, which);
            }
        };
        d.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                if (!set[0]) {
                    answer.answer(false, null);
                }
            }
        });
        open(d, answer);
    }

    private static void open(AlertDialog d, Dialogs.Answer answer) {
        try {
            d.show();
        } catch (RuntimeException e) { // No window for dialogs.
            Log.w(Factory.TAG, "no dialog", e);
            answer.answer(false, null);
        }
    }

    /** The number of the week as in ISO 8601. */
    static String week(Calendar at) {
        GregorianCalendar c = new GregorianCalendar(at.get(Calendar.YEAR), at.get(Calendar.MONTH), at.get(Calendar.DAY_OF_MONTH));
        c.add(Calendar.DAY_OF_MONTH, 3 - (c.get(Calendar.DAY_OF_WEEK) + 5) % 7); // The Thursday of the same week.
        return String.format(Locale.US, "%04d-W%02d", c.get(Calendar.YEAR), (c.get(Calendar.DAY_OF_YEAR) - 1) / 7 + 1);
    }

    private static Calendar parse(String value) {
        Calendar c = Calendar.getInstance();
        Matcher date = Pattern.compile("(\\d{4,})-(\\d\\d)(?:-(\\d\\d))?").matcher(value == null ? "" : value);
        if (date.find()) {
            c.set(Integer.parseInt(date.group(1)), Integer.parseInt(date.group(2)) - 1,
                    date.group(3) == null ? 1 : Integer.parseInt(date.group(3)));
        }
        Matcher time = Pattern.compile("(\\d\\d):(\\d\\d)").matcher(value == null ? "" : value);
        if (time.find()) {
            c.set(Calendar.HOUR_OF_DAY, Integer.parseInt(time.group(1)));
            c.set(Calendar.MINUTE, Integer.parseInt(time.group(2)));
        }
        return c;
    }
}
