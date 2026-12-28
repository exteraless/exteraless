package org.telegram.ui.Components;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.content.Context;
import android.text.SpannableStringBuilder;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.telegram.messenger.ApplicationLoader;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class QuoteSpanTest {

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        ApplicationLoader.applicationContext = context;
    }

    @Test
    public void reversedSelectionQuotesLongTextAfterBlankLine() {
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 1666; i++) {
            longText.append((char) ('a' + (i % 26)));
        }
        String prefix = "some text\n\n";
        String source = prefix + longText;
        SpannableStringBuilder editable = new SpannableStringBuilder(source);

        // Selection handles can be dragged backwards, so getSelectionStart() > getSelectionEnd().
        int selectedFromEnd = source.length();
        int selectedFromStart = prefix.length();
        int selection = QuoteSpan.putQuoteToEditable(editable, selectedFromEnd, selectedFromStart, false);

        assertEquals(source + "\n", editable.toString());
        assertEquals(editable.length(), selection);
        QuoteSpan.QuoteStyleSpan[] spans = editable.getSpans(0, editable.length(), QuoteSpan.QuoteStyleSpan.class);
        assertEquals(1, spans.length);
        assertEquals(prefix.length(), editable.getSpanStart(spans[0]));
        assertEquals(source.length(), editable.getSpanEnd(spans[0]));
        QuoteSpan[] quoteSpans = editable.getSpans(0, editable.length(), QuoteSpan.class);
        assertEquals(1, quoteSpans.length);
        assertEquals(prefix.length(), editable.getSpanStart(quoteSpans[0]));
        assertEquals(source.length(), editable.getSpanEnd(quoteSpans[0]));
    }

    @Test
    public void reversedSelectionInMiddleOfLineQuotesSelectedRange() {
        String prefix = "before ";
        String selected = "quoted text";
        String suffix = " after";
        SpannableStringBuilder editable = new SpannableStringBuilder(prefix + selected + suffix);

        // Backwards selection starting at the end of "quoted text" and ending at its first character.
        int selectedFromEnd = prefix.length() + selected.length();
        int selectedFromStart = prefix.length();
        int selection = QuoteSpan.putQuoteToEditable(editable, selectedFromEnd, selectedFromStart, false);

        assertEquals(prefix + "\n" + selected + "\n" + suffix, editable.toString());
        QuoteSpan.QuoteStyleSpan[] spans = editable.getSpans(0, editable.length(), QuoteSpan.QuoteStyleSpan.class);
        assertEquals(1, spans.length);
        assertEquals(prefix.length() + 1, editable.getSpanStart(spans[0]));
        assertEquals(prefix.length() + 1 + selected.length(), editable.getSpanEnd(spans[0]));
        assertEquals(prefix.length() + 1 + selected.length() + 1, selection);
    }

    @Test
    public void orderedSelectionStillQuotes() {
        String prefix = "some text\n\n";
        String source = prefix + "long text";
        SpannableStringBuilder editable = new SpannableStringBuilder(source);

        int selection = QuoteSpan.putQuoteToEditable(editable, prefix.length(), source.length(), false);

        assertEquals(source + "\n", editable.toString());
        assertEquals(editable.length(), selection);
        QuoteSpan.QuoteStyleSpan[] spans = editable.getSpans(0, editable.length(), QuoteSpan.QuoteStyleSpan.class);
        assertEquals(1, spans.length);
        assertEquals(prefix.length(), editable.getSpanStart(spans[0]));
        assertEquals(source.length(), editable.getSpanEnd(spans[0]));
    }
}
