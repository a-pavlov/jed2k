/*
 * Created by Angel Leon (@gubatron), Alden Torres (aldenml)
 * Copyright (c) 2011-2016, FrostWire(R). All rights reserved.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package org.dkf.jmule.views;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Paint;
import android.os.Parcelable;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.dkf.jmule.Constants;
import org.dkf.jmule.R;
import org.dkf.jmule.util.UIUtils;

/**
 * Search progress view with shimmer skeleton loading instead of a spinner.
 */
public class SearchProgressView extends LinearLayout {

    private LinearLayout shimmerContainer;
    private LinearLayout feedbackContainer;
    private Button buttonCancel;
    private TextView textNoResults;
    private TextView textTryOtherKeywords;
    private TextView textTryFrostWirePlus;

    private boolean progressEnabled;
    private CurrentQueryReporter currentQueryReporter;
    private ValueAnimator shimmerAnimator;

    public SearchProgressView(Context context, AttributeSet attrs) {
        super(context, attrs);
        this.progressEnabled = true;
    }

    @Override
    protected void onRestoreInstanceState(Parcelable state) {
        super.onRestoreInstanceState(state);
    }

    public void setProgressEnabled(boolean enabled) {
        if (this.progressEnabled != enabled) {
            this.progressEnabled = enabled;
            if (enabled) {
                startProgress();
            } else {
                stopProgress();
            }
        }
    }

    public void setCancelOnClickListener(OnClickListener l) {
        buttonCancel.setOnClickListener(l);
    }

    public void showRetryViews() {
        if (textTryOtherKeywords != null) textTryOtherKeywords.setVisibility(View.VISIBLE);
        if (Constants.IS_GOOGLE_PLAY_DISTRIBUTION && textTryFrostWirePlus != null) {
            textTryFrostWirePlus.setVisibility(View.VISIBLE);
        }
    }

    public void hideRetryViews() {
        if (textTryOtherKeywords != null) textTryOtherKeywords.setVisibility(View.GONE);
        if (textTryFrostWirePlus != null) textTryFrostWirePlus.setVisibility(View.GONE);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        View.inflate(getContext(), R.layout.view_search_progress, this);
        if (isInEditMode()) return;

        shimmerContainer = findViewById(R.id.view_search_progress_shimmer_container);
        feedbackContainer = findViewById(R.id.view_search_progress_feedback_container);
        buttonCancel = findViewById(R.id.view_search_progress_button_cancel);
        textNoResults = findViewById(R.id.view_search_progress_text_no_results_feedback);
        textTryOtherKeywords = findViewById(R.id.view_search_progress_try_other_keywords);
        textTryFrostWirePlus = findViewById(R.id.view_search_progress_try_frostwire_plus);

        if (textTryFrostWirePlus != null) {
            textTryFrostWirePlus.setPaintFlags(textTryFrostWirePlus.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        }
        if (Constants.IS_GOOGLE_PLAY_DISTRIBUTION && textTryFrostWirePlus != null) {
            initTryFrostWirePlusListener();
        }
    }

    private void initTryFrostWirePlusListener() {
        textTryFrostWirePlus.setOnClickListener(v ->
                UIUtils.openURL(getContext(), "www.google.com&context=retryNoSearchResults"));
    }

    private void startProgress() {
        // Show shimmer, hide feedback
        if (shimmerContainer != null) shimmerContainer.setVisibility(View.VISIBLE);
        if (feedbackContainer != null) feedbackContainer.setVisibility(View.GONE);
        if (textNoResults != null) textNoResults.setVisibility(View.GONE);
        hideRetryViews();
        startShimmerAnimation();
    }

    private void stopProgress() {
        stopShimmerAnimation();
        // Hide shimmer, show feedback
        if (shimmerContainer != null) shimmerContainer.setVisibility(View.GONE);
        if (feedbackContainer != null) feedbackContainer.setVisibility(View.VISIBLE);
        if (textNoResults != null) textNoResults.setVisibility(View.VISIBLE);
        if (buttonCancel != null) buttonCancel.setText(R.string.retry_search);

        if (currentQueryReporter != null && currentQueryReporter.getCurrentQuery() != null) {
            showRetryViews();
        } else {
            hideRetryViews();
        }
    }

    /** Pulse alpha on shimmer cards to simulate glow sweep */
    private void startShimmerAnimation() {
        if (shimmerContainer == null) return;
        stopShimmerAnimation();
        shimmerAnimator = ValueAnimator.ofFloat(0.4f, 1.0f);
        shimmerAnimator.setDuration(900);
        shimmerAnimator.setRepeatMode(ValueAnimator.REVERSE);
        shimmerAnimator.setRepeatCount(ValueAnimator.INFINITE);
        shimmerAnimator.addUpdateListener(anim -> {
            if (shimmerContainer != null) {
                shimmerContainer.setAlpha((float) anim.getAnimatedValue());
            }
        });
        shimmerAnimator.start();
    }

    private void stopShimmerAnimation() {
        if (shimmerAnimator != null) {
            shimmerAnimator.cancel();
            shimmerAnimator = null;
        }
        if (shimmerContainer != null) shimmerContainer.setAlpha(1f);
    }

    @Override
    public void setOnTouchListener(OnTouchListener l) {
        final int childCount = getChildCount();
        for (int i = 0; i < childCount; i++) {
            getChildAt(i).setOnTouchListener(l);
        }
        super.setOnTouchListener(l);
    }

    public void setCurrentQueryReporter(CurrentQueryReporter currentQueryReporter) {
        this.currentQueryReporter = currentQueryReporter;
    }

    public interface CurrentQueryReporter {
        String getCurrentQuery();
    }
}
