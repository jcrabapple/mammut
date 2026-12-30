package org.joinmastodon.android.ui.drawables;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;

import org.joinmastodon.android.R;
import org.joinmastodon.android.ui.utils.UiUtils;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import me.grishka.appkit.utils.V;

/**
 * MAMMUT: editorial card surface for quoted posts — soft tonal container fill,
 * hairline perimeter outline, clipped start-edge accent rail, and optional
 * low-opacity opening quotation mark in the top-end corner.
 */
public class QuoteCardDrawable extends Drawable{
	public static final int CORNER_RADIUS_DP=14;
	public static final float ACCENT_WIDTH_DP=3.5f;
	public static final int QUOTE_MARK_WIDTH_DP=18;
	public static final int QUOTE_MARK_HEIGHT_DP=15;
	public static final int QUOTE_MARK_INSET_DP=14;

	private final Paint fillPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint strokePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint accentPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
	private final RectF cardRect=new RectF();
	private final RectF strokeRect=new RectF();
	private final Path clipPath=new Path();

	private final float cornerRadius;
	private final float accentWidth;
	private final float strokeWidth;
	private final int quoteMarkWidth;
	private final int quoteMarkHeight;
	private final int quoteMarkInset;
	private final int minHeightForQuoteMark;

	@Nullable
	private final Drawable quoteMark;

	private int baseFillAlpha;
	private int baseStrokeAlpha;
	private int baseAccentAlpha;
	private int baseQuoteMarkAlpha;
	private int cardAlpha=255;

	private boolean accentEnabled=true;
	private boolean showQuoteMark;
	private Boolean rtlOverride;

	public QuoteCardDrawable(@NonNull Context context, boolean showQuoteMark){
		this.showQuoteMark=showQuoteMark;
		cornerRadius=V.dp(CORNER_RADIUS_DP);
		accentWidth=V.dp(ACCENT_WIDTH_DP);
		strokeWidth=Math.max(1f, V.dp(1));
		quoteMarkWidth=V.dp(QUOTE_MARK_WIDTH_DP);
		quoteMarkHeight=V.dp(QUOTE_MARK_HEIGHT_DP);
		quoteMarkInset=V.dp(QUOTE_MARK_INSET_DP);
		minHeightForQuoteMark=V.dp(36);

		Drawable rawMark=context.getResources().getDrawable(R.drawable.quote, context.getTheme());
		quoteMark=rawMark!=null ? rawMark.mutate() : null;

		fillPaint.setStyle(Paint.Style.FILL);
		strokePaint.setStyle(Paint.Style.STROKE);
		strokePaint.setStrokeWidth(strokeWidth);
		accentPaint.setStyle(Paint.Style.FILL);

		refreshTheme(context);
	}

	public void refreshTheme(@NonNull Context context){
		int surface=UiUtils.getThemeColor(context, R.attr.colorM3Surface);
		int surfaceVariant=UiUtils.getThemeColor(context, R.attr.colorM3SurfaceVariant);
		int outlineVariant=UiUtils.getThemeColor(context, R.attr.colorM3OutlineVariant);
		int outline=UiUtils.getThemeColor(context, R.attr.colorM3Outline);
		int accent=UiUtils.getThemeColor(context, R.attr.colorM3Secondary);
		boolean darkTheme=UiUtils.isDarkTheme();

		int fillColor=computeFillColor(surface, surfaceVariant, accent, darkTheme);
		int strokeColor=computeStrokeColor(outlineVariant, outline, darkTheme);
		int accentColor=computeAccentColor(accent, darkTheme);
		int markColor=computeQuoteMarkColor(accent, darkTheme);

		fillPaint.setColor(fillColor);
		baseFillAlpha=Color.alpha(fillColor);

		strokePaint.setColor(strokeColor);
		baseStrokeAlpha=Color.alpha(strokeColor);

		accentPaint.setColor(accentColor);
		baseAccentAlpha=Color.alpha(accentColor);

		baseQuoteMarkAlpha=Color.alpha(markColor);
		if(quoteMark!=null){
			quoteMark.setColorFilter(markColor | 0xFF000000, PorterDuff.Mode.SRC_IN);
		}
		applyAlpha();
		invalidateSelf();
	}

	public void setShowQuoteMark(boolean showQuoteMark){
		if(this.showQuoteMark!=showQuoteMark){
			this.showQuoteMark=showQuoteMark;
			invalidateSelf();
		}
	}

	public void setAccentEnabled(boolean accentEnabled){
		if(this.accentEnabled!=accentEnabled){
			this.accentEnabled=accentEnabled;
			invalidateSelf();
		}
	}

	public void setRtl(boolean rtl){
		rtlOverride=rtl;
	}

	private boolean isRtl(){
		if(rtlOverride!=null)
			return rtlOverride;
		return getLayoutDirection()==View.LAYOUT_DIRECTION_RTL;
	}

	/**
	 * Computes a translucent tonal fill color that separates quoted posts from the
	 * timeline background across Light, Dark, True Black, and alternating-tint rows.
	 */
	@ColorInt
	public static int computeFillColor(@ColorInt int surface, @ColorInt int surfaceVariant, @ColorInt int accent, boolean darkTheme){
		boolean trueBlack=darkTheme && isNearBlack(surface);
		float accentMix=darkTheme ? 0.08f : 0.06f;
		int tinted=mixRgb(surfaceVariant, accent, accentMix);
		int alpha;
		if(trueBlack){
			// True Black uses a very dark surfaceVariant (#151723 / #171717), so raise
			// alpha so the elevated card remains clearly distinguishable from #000000.
			alpha=0xC8; // ~78%
		}else if(darkTheme){
			alpha=0x61; // ~38%
		}else{
			alpha=0x73; // ~45%
		}
		return withAlpha(tinted, alpha);
	}

	@ColorInt
	public static int computeStrokeColor(@ColorInt int outlineVariant, @ColorInt int outline, boolean darkTheme){
		int blended=mixRgb(outlineVariant, outline, darkTheme ? 0.22f : 0.16f);
		return withAlpha(blended, darkTheme ? 0xB8 : 0xCC);
	}

	@ColorInt
	public static int computeAccentColor(@ColorInt int accent, boolean darkTheme){
		return withAlpha(accent, darkTheme ? 0xBF : 0xB3);
	}

	@ColorInt
	public static int computeQuoteMarkColor(@ColorInt int accent, boolean darkTheme){
		return withAlpha(accent, darkTheme ? 0x38 : 0x30);
	}

	static boolean isNearBlack(@ColorInt int color){
		int r=(color >> 16) & 0xFF;
		int g=(color >> 8) & 0xFF;
		int b=color & 0xFF;
		return r<=8 && g<=8 && b<=8;
	}

	@ColorInt
	static int mixRgb(@ColorInt int a, @ColorInt int b, float ratioB){
		float clamped=Math.max(0f, Math.min(1f, ratioB));
		float ratioA=1f-clamped;
		int r=Math.round(((a >> 16) & 0xFF)*ratioA+((b >> 16) & 0xFF)*clamped);
		int g=Math.round(((a >> 8) & 0xFF)*ratioA+((b >> 8) & 0xFF)*clamped);
		int bl=Math.round((a & 0xFF)*ratioA+(b & 0xFF)*clamped);
		return 0xFF000000 | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (bl & 0xFF);
	}

	@ColorInt
	static int withAlpha(@ColorInt int color, int alpha){
		int a=Math.max(0, Math.min(255, alpha));
		return (color & 0x00FFFFFF) | (a << 24);
	}

	@Override
	public void draw(@NonNull Canvas canvas){
		Rect b=getBounds();
		if(b.isEmpty() || cardAlpha<=0)
			return;

		cardRect.set(b);
		canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, fillPaint);

		float inset=strokeWidth*0.5f;
		strokeRect.set(cardRect);
		strokeRect.inset(inset, inset);
		float strokeRadius=Math.max(0f, cornerRadius-inset);
		canvas.drawRoundRect(strokeRect, strokeRadius, strokeRadius, strokePaint);

		boolean rtl=isRtl();
		if(accentEnabled){
			clipPath.rewind();
			clipPath.addRoundRect(cardRect, cornerRadius, cornerRadius, Path.Direction.CW);
			canvas.save();
			canvas.clipPath(clipPath);
			if(rtl){
				canvas.drawRect(cardRect.right-accentWidth, cardRect.top, cardRect.right, cardRect.bottom, accentPaint);
			}else{
				canvas.drawRect(cardRect.left, cardRect.top, cardRect.left+accentWidth, cardRect.bottom, accentPaint);
			}
			canvas.restore();
		}

		if(showQuoteMark && quoteMark!=null && b.height()>=minHeightForQuoteMark){
			int markTop=b.top+quoteMarkInset;
			int markLeft=rtl ? b.left+quoteMarkInset : b.right-quoteMarkInset-quoteMarkWidth;
			quoteMark.setBounds(markLeft, markTop, markLeft+quoteMarkWidth, markTop+quoteMarkHeight);
			quoteMark.draw(canvas);
		}
	}

	private void applyAlpha(){
		fillPaint.setAlpha((baseFillAlpha*cardAlpha)/255);
		strokePaint.setAlpha((baseStrokeAlpha*cardAlpha)/255);
		accentPaint.setAlpha((baseAccentAlpha*cardAlpha)/255);
		if(quoteMark!=null){
			quoteMark.setAlpha((baseQuoteMarkAlpha*cardAlpha)/255);
		}
	}

	@Override
	public void setAlpha(int alpha){
		int clamped=Math.max(0, Math.min(255, alpha));
		if(cardAlpha!=clamped){
			cardAlpha=clamped;
			applyAlpha();
		}
	}

	@Override
	public int getAlpha(){
		return cardAlpha;
	}

	@Override
	public void setColorFilter(@Nullable ColorFilter colorFilter){
		fillPaint.setColorFilter(colorFilter);
		strokePaint.setColorFilter(colorFilter);
		accentPaint.setColorFilter(colorFilter);
		if(quoteMark!=null)
			quoteMark.setColorFilter(colorFilter);
	}

	@Override
	public int getOpacity(){
		return PixelFormat.TRANSLUCENT;
	}
}
