package org.joinmastodon.android.ui.views;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.joinmastodon.android.GlobalUserPreferences.AlternatingPostTintTone;
import org.joinmastodon.android.GlobalUserPreferences.PostDividerStyle;
import org.joinmastodon.android.GlobalUserPreferences.PostSpacing;
import org.joinmastodon.android.R;
import org.joinmastodon.android.fragments.settings.SettingsAccessibilityFragment;
import org.joinmastodon.android.ui.OutlineProviders;
import org.joinmastodon.android.ui.utils.PostSeparationPolicy;
import org.joinmastodon.android.ui.utils.UiUtils;

import androidx.annotation.NonNull;
import me.grishka.appkit.utils.V;

/**
 * Live 2-post timeline preview displayed at the top of Accessibility settings so users can
 * immediately see how post dividers, post spacing, and alternating post backgrounds combine.
 */
public class PostSeparationPreviewView extends FrameLayout{
	private final LinearLayout card;
	private final LinearLayout secondPostRow;
	private final SeparatorPreviewView separatorView;

	public PostSeparationPreviewView(@NonNull Context context){
		super(context);
		setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		setPaddingRelative(V.dp(16), V.dp(12), V.dp(16), V.dp(4));

		card=new LinearLayout(context);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setBackgroundColor(UiUtils.getThemeColor(context, R.attr.colorM3Surface));
		card.setOutlineProvider(OutlineProviders.roundedRect(12));
		card.setClipToOutline(true);

		GradientDrawable border=new GradientDrawable();
		border.setColor(Color.TRANSPARENT);
		border.setCornerRadius(V.dp(12));
		border.setStroke(V.dp(1), UiUtils.getThemeColor(context, R.attr.colorM3OutlineVariant));
		card.setForeground(border);

		LinearLayout contentGroup=new LinearLayout(context);
		contentGroup.setOrientation(LinearLayout.VERTICAL);
		contentGroup.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);

		TextView headerLabel=new TextView(context);
		headerLabel.setText(R.string.settings_post_separation_preview_label);
		headerLabel.setTextAppearance(R.style.m3_label_medium);
		headerLabel.setTextColor(UiUtils.getThemeColor(context, R.attr.colorM3OnSurfaceVariant));
		headerLabel.setPaddingRelative(V.dp(16), V.dp(10), V.dp(16), V.dp(6));
		contentGroup.addView(headerLabel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

		View headerDivider=new View(context);
		headerDivider.setBackgroundColor(UiUtils.getThemeColor(context, R.attr.colorM3OutlineVariant));
		headerDivider.setAlpha(0.5f);
		contentGroup.addView(headerDivider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, V.dp(0.5f))));

		LinearLayout firstPostRow=buildMockPostRow(
				context,
				"A",
				UiUtils.getThemeColor(context, R.attr.colorM3PrimaryContainer),
				UiUtils.getThemeColor(context, R.attr.colorM3OnPrimaryContainer),
				R.string.settings_post_separation_preview_author_1,
				R.string.settings_post_separation_preview_handle_1,
				R.string.settings_post_separation_preview_body_1
		);
		contentGroup.addView(firstPostRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

		separatorView=new SeparatorPreviewView(context);
		contentGroup.addView(separatorView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));

		secondPostRow=buildMockPostRow(
				context,
				"S",
				UiUtils.getThemeColor(context, R.attr.colorM3SecondaryContainer),
				UiUtils.getThemeColor(context, R.attr.colorM3OnSecondaryContainer),
				R.string.settings_post_separation_preview_author_2,
				R.string.settings_post_separation_preview_handle_2,
				R.string.settings_post_separation_preview_body_2
		);
		contentGroup.addView(secondPostRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

		card.addView(contentGroup, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		addView(card, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

		setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
	}

	private static LinearLayout buildMockPostRow(Context context, String initial, int avatarBg, int avatarFg, int authorRes, int handleRes, int bodyRes){
		LinearLayout row=new LinearLayout(context);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setPaddingRelative(V.dp(16), V.dp(10), V.dp(16), V.dp(10));

		TextView avatar=new TextView(context);
		avatar.setText(initial);
		avatar.setTextColor(avatarFg);
		avatar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
		avatar.setTypeface(avatar.getTypeface(), Typeface.BOLD);
		avatar.setGravity(Gravity.CENTER);
		GradientDrawable avatarBgDrawable=new GradientDrawable();
		avatarBgDrawable.setShape(GradientDrawable.OVAL);
		avatarBgDrawable.setColor(avatarBg);
		avatar.setBackground(avatarBgDrawable);
		LinearLayout.LayoutParams avatarLp=new LinearLayout.LayoutParams(V.dp(32), V.dp(32));
		avatarLp.topMargin=V.dp(2);
		row.addView(avatar, avatarLp);

		LinearLayout column=new LinearLayout(context);
		column.setOrientation(LinearLayout.VERTICAL);
		LinearLayout.LayoutParams columnLp=new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
		columnLp.setMarginStart(V.dp(12));

		LinearLayout metaRow=new LinearLayout(context);
		metaRow.setOrientation(LinearLayout.HORIZONTAL);
		metaRow.setGravity(Gravity.CENTER_VERTICAL);

		TextView author=new TextView(context);
		author.setText(authorRes);
		author.setTextColor(UiUtils.getThemeColor(context, R.attr.colorM3OnSurface));
		author.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
		author.setTypeface(author.getTypeface(), Typeface.BOLD);
		author.setSingleLine(true);
		author.setEllipsize(TextUtils.TruncateAt.END);
		metaRow.addView(author, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

		TextView handle=new TextView(context);
		handle.setText(handleRes);
		handle.setTextColor(UiUtils.getThemeColor(context, R.attr.colorM3OnSurfaceVariant));
		handle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
		handle.setSingleLine(true);
		handle.setEllipsize(TextUtils.TruncateAt.END);
		LinearLayout.LayoutParams handleLp=new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
		handleLp.setMarginStart(V.dp(6));
		metaRow.addView(handle, handleLp);

		column.addView(metaRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

		TextView body=new TextView(context);
		body.setText(bodyRes);
		body.setTextColor(UiUtils.getThemeColor(context, R.attr.colorM3OnSurface));
		body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
		body.setSingleLine(true);
		body.setEllipsize(TextUtils.TruncateAt.END);
		LinearLayout.LayoutParams bodyLp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
		bodyLp.topMargin=V.dp(2);
		column.addView(body, bodyLp);

		row.addView(column, columnLp);
		return row;
	}

	public void update(PostDividerStyle dividerStyle, PostSpacing postSpacing, boolean alternatingTint, AlternatingPostTintTone tintTone, int tintOpacityPercent){
		PostDividerStyle resolvedStyle=dividerStyle!=null ? dividerStyle : PostDividerStyle.NONE;
		PostSpacing resolvedSpacing=postSpacing!=null ? postSpacing : PostSpacing.DEFAULT;
		AlternatingPostTintTone resolvedTone=tintTone!=null ? tintTone : AlternatingPostTintTone.NEUTRAL;
		int resolvedOpacity=PostSeparationPolicy.normalizeAlternatingTintOpacity(tintOpacityPercent);

		Context ctx=getContext();
		if(alternatingTint){
			int tintColor=PostSeparationPolicy.resolveAlternatingTintColor(
					resolvedTone,
					UiUtils.getThemeColor(ctx, R.attr.colorM3OnSurface),
					UiUtils.getThemeColor(ctx, R.attr.colorM3Primary),
					UiUtils.getThemeColor(ctx, R.attr.colorM3Secondary),
					UiUtils.getThemeColor(ctx, R.attr.colorM3Tertiary)
			);
			int alpha=PostSeparationPolicy.alternatingTintAlpha(resolvedOpacity);
			secondPostRow.setBackgroundColor(PostSeparationPolicy.withAlpha(tintColor, alpha));
		}else{
			secondPostRow.setBackgroundColor(Color.TRANSPARENT);
		}

		separatorView.update(resolvedStyle, resolvedSpacing);

		String dividerLabel=SettingsAccessibilityFragment.getDividerStyleLabel(ctx, resolvedStyle);
		String spacingLabel=SettingsAccessibilityFragment.getPostSpacingLabel(ctx, resolvedSpacing);
		String tintLabel=alternatingTint
				? ctx.getString(
						R.string.settings_post_separation_preview_tint_on,
						SettingsAccessibilityFragment.getAlternatingTintToneLabel(ctx, resolvedTone),
						resolvedOpacity
				)
				: ctx.getString(R.string.settings_accessibility_off);
		setContentDescription(ctx.getString(R.string.settings_post_separation_preview_desc, dividerLabel, spacingLabel, tintLabel));
	}

	private static final class SeparatorPreviewView extends View{
		private final Paint linePaint=new Paint();
		private final Paint bandFillPaint=new Paint();
		private final Paint bandEdgePaint=new Paint();
		private PostDividerStyle style=PostDividerStyle.NONE;
		private float subtleStrokePx;
		private int bandHeightPx;

		SeparatorPreviewView(Context context){
			super(context);
			linePaint.setStyle(Paint.Style.STROKE);
			bandFillPaint.setStyle(Paint.Style.FILL);
			bandEdgePaint.setStyle(Paint.Style.STROKE);
			refreshColors(context);
		}

		private void refreshColors(Context context){
			TypedArray ta=context.obtainStyledAttributes(new int[]{R.attr.timelineDividerHeight});
			try{
				subtleStrokePx=ta.getDimension(0, V.dp(0.5f));
			}finally{
				ta.recycle();
			}
			bandFillPaint.setColor(UiUtils.getThemeColor(context, R.attr.colorM3SurfaceVariant));
			bandEdgePaint.setColor(UiUtils.getThemeColor(context, R.attr.colorM3OutlineVariant));
			bandEdgePaint.setStrokeWidth(Math.max(1, V.dp(1)));
		}

		void update(PostDividerStyle style, PostSpacing spacing){
			this.style=style;
			Context ctx=getContext();
			refreshColors(ctx);

			int boundaryPx=V.dp(PostSeparationPolicy.boundaryBottomOffsetDp(style, spacing));
			bandHeightPx=V.dp(PostSeparationPolicy.bandHeightDp(style));
			int heightPx=boundaryPx;
			if(style==PostDividerStyle.SUBTLE){
				linePaint.setColor(UiUtils.getThemeColor(ctx, R.attr.colorTimelineDivider));
				linePaint.setStrokeWidth(subtleStrokePx);
				heightPx=Math.max(boundaryPx, Math.max(1, (int) Math.ceil(subtleStrokePx)));
			}else if(style==PostDividerStyle.HIGH_CONTRAST){
				linePaint.setColor(UiUtils.getThemeColor(ctx, R.attr.colorM3Outline));
				int highContrastPx=V.dp(2);
				linePaint.setStrokeWidth(highContrastPx);
				heightPx=Math.max(boundaryPx, highContrastPx);
			}

			ViewGroup.LayoutParams lp=getLayoutParams();
			if(lp!=null && lp.height!=heightPx){
				lp.height=heightPx;
				setLayoutParams(lp);
			}
			invalidate();
		}

		@Override
		protected void onDraw(@NonNull Canvas canvas){
			super.onDraw(canvas);
			int h=getHeight();
			int w=getWidth();
			if(h<=0 || w<=0 || style==PostDividerStyle.NONE)
				return;

			if(style==PostDividerStyle.BAND){
				float centerY=h/2f;
				float halfBand=bandHeightPx/2f;
				float bandTop=centerY-halfBand;
				float bandBottom=centerY+halfBand;
				canvas.drawRect(0, bandTop, w, bandBottom, bandFillPaint);
				float halfEdge=bandEdgePaint.getStrokeWidth()/2f;
				canvas.drawLine(0, bandTop+halfEdge, w, bandTop+halfEdge, bandEdgePaint);
				canvas.drawLine(0, bandBottom-halfEdge, w, bandBottom-halfEdge, bandEdgePaint);
				return;
			}

			float y=h/2f;
			int stroke=Math.max(1, Math.round(linePaint.getStrokeWidth()));
			if(stroke%2==1 && h%2==0){
				y-=0.5f;
			}
			canvas.drawLine(0, y, w, y, linePaint);
		}
	}
}
