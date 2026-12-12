package org.joinmastodon.android.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Looper;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.AnimationUtils;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.joinmastodon.android.R;
import org.joinmastodon.android.ui.utils.UiUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import me.grishka.appkit.utils.CubicBezierInterpolator;
import me.grishka.appkit.utils.V;

public class Snackbar{
	public static final int DURATION_SHORT=2500;
	public static final int DURATION_LONG=4000;

	private static Snackbar current;

	private final Context context;
	private int bottomOffset;
	private final boolean compactAvoidFab;
	private int maxContentWidthPx;
	private FrameLayout windowView;
	private LinearLayout contentView;
	private Animator currentAnim;
	private Runnable dismissRunnable=this::dismiss;
	private ViewGroup containerView;
	private WindowManager.LayoutParams windowLayoutParams;
	private boolean persistent;
	private float swipeDistance;
	private boolean dismissedByGesture;
	private Runnable dismissListener;
	private boolean ignoreTouchEvents;
	private int duration=DURATION_LONG;
	private GestureDetector gestureDetector;
	private GestureDetector.SimpleOnGestureListener gestureListener=new GestureDetector.SimpleOnGestureListener(){
		@Override
		public boolean onFling(@Nullable MotionEvent e1, @NonNull MotionEvent e2, float velocityX, float velocityY){
			if(Math.abs(velocityX)>Math.abs(velocityY)){
				dismissByGesture(velocityX, velocityX>0);
			}
			return true;
		}

		@Override
		public boolean onScroll(@Nullable MotionEvent e1, @NonNull MotionEvent e2, float distanceX, float distanceY){
			swipeDistance-=distanceX;
			contentView.setTranslationX(swipeDistance);
			contentView.setAlpha(1f-Math.abs(swipeDistance)/Math.max(1f, contentView.getWidth()));
			return true;
		}
	};

	private Snackbar(Context context, String text, String action, Runnable onActionClick, int bottomOffset, boolean persistent, int duration, boolean compactAvoidFab){
		this.context=context;
		this.bottomOffset=bottomOffset;
		this.compactAvoidFab=compactAvoidFab;
		this.persistent=persistent;
		this.duration=duration;

		gestureDetector=new GestureDetector(context, gestureListener);

		int screenWidth=context.getResources().getDisplayMetrics().widthPixels;
		float density=context.getResources().getDisplayMetrics().density;
		CompactLayout layout=CompactLayout.compute(compactAvoidFab, screenWidth, density);
		this.maxContentWidthPx=layout.maxWidthPx;

		windowView=new WindowFrameLayout(context);
		windowView.setClipToPadding(false);
		windowView.setClipChildren(false);

		int surfaceColor=UiUtils.getThemeColor(context, R.attr.colorM3SurfaceVariant);
		int onSurfaceColor=UiUtils.getThemeColor(context, R.attr.colorM3OnSurface);
		int outlineColor=UiUtils.getThemeColor(context, R.attr.colorM3Outline);
		int primaryColor=UiUtils.getThemeColor(context, R.attr.colorM3Primary);
		int strokeColor=withAlpha(outlineColor, 0x47); // ~28% alpha hairline border
		int dividerColor=withAlpha(outlineColor, 0x3D); // ~24% alpha subtle divider

		GradientDrawable pillBg=new GradientDrawable();
		pillBg.setShape(GradientDrawable.RECTANGLE);
		pillBg.setColor(surfaceColor);
		pillBg.setCornerRadius(V.dp(22));
		pillBg.setStroke(V.dp(1), strokeColor);

		contentView=new LinearLayout(context);
		contentView.setOrientation(LinearLayout.HORIZONTAL);
		contentView.setGravity(Gravity.CENTER_VERTICAL);
		contentView.setBaselineAligned(false);
		contentView.setBackground(pillBg);
		contentView.setElevation(V.dp(6));
		contentView.setMinimumHeight(V.dp(44));
		if(action!=null){
			contentView.setPaddingRelative(V.dp(18), V.dp(4), V.dp(6), V.dp(4));
		}else{
			contentView.setPaddingRelative(V.dp(18), V.dp(10), V.dp(18), V.dp(10));
		}

		FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
		lp.gravity=Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
		lp.leftMargin=V.dp(CompactLayout.OUTER_MARGIN_DP);
		lp.rightMargin=V.dp(CompactLayout.OUTER_MARGIN_DP);
		lp.topMargin=V.dp(10);
		lp.bottomMargin=V.dp(compactAvoidFab ? (CompactLayout.OUTER_MARGIN_DP+CompactLayout.FAB_VERTICAL_CENTER_OFFSET_DP) : CompactLayout.OUTER_MARGIN_DP);
		windowView.addView(contentView, lp);

		TextView textView=new TextView(context);
		textView.setTextAppearance(R.style.m3_body_medium);
		textView.setTextColor(onSurfaceColor);
		textView.setMaxLines(compactAvoidFab ? 1 : 2);
		textView.setEllipsize(TextUtils.TruncateAt.END);
		textView.setText(text);
		textView.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
		if(action!=null){
			textView.setPadding(0, V.dp(6), 0, V.dp(6));
			LinearLayout.LayoutParams tlp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
			contentView.addView(textView, tlp);

			View divider=new View(context);
			divider.setBackgroundColor(dividerColor);
			LinearLayout.LayoutParams dlp=new LinearLayout.LayoutParams(V.dp(1), V.dp(18));
			dlp.setMarginStart(V.dp(12));
			dlp.setMarginEnd(V.dp(4));
			contentView.addView(divider, dlp);

			Button button=new Button(context);
			button.setTextAppearance(R.style.m3_label_large);
			button.setAllCaps(false);
			button.setTextColor(primaryColor);
			GradientDrawable rippleMask=new GradientDrawable();
			rippleMask.setShape(GradientDrawable.RECTANGLE);
			rippleMask.setColor(Color.BLACK);
			rippleMask.setCornerRadius(V.dp(18));
			button.setBackground(new RippleDrawable(ColorStateList.valueOf(withAlpha(primaryColor, 0x33)), null, rippleMask));
			button.setText(action);
			button.setMinWidth(0);
			button.setMinimumWidth(0);
			button.setMinHeight(0);
			button.setMinimumHeight(0);
			button.setPadding(V.dp(12), 0, V.dp(12), 0);
			button.setStateListAnimator(null);
			button.setOnClickListener(v->{
				if(onActionClick!=null)
					onActionClick.run();
			});
			LinearLayout.LayoutParams blp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, V.dp(36));
			contentView.addView(button, blp);
		}else{
			LinearLayout.LayoutParams tlp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
			contentView.addView(textView, tlp);
		}
	}

	private static int withAlpha(int color, int alpha){
		return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
	}

	/**
	 * Shows a Mammut-styled bottom-centered toast when {@code context} resolves to a live,
	 * attached Activity on the main thread, and falls back safely to a system {@link Toast}
	 * otherwise (e.g., Application context, Service, finishing Activity, or background thread).
	 */
	public static void showMessage(@Nullable Context context, @StringRes int textRes, int durationMs){
		if(context==null)
			return;
		showMessage(context, context.getString(textRes), durationMs);
	}

	public static void showMessage(@Nullable Context context, @Nullable CharSequence text, int durationMs){
		if(context==null || TextUtils.isEmpty(text))
			return;
		Activity activity=findAttachedActivity(context);
		if(activity!=null && Looper.myLooper()==Looper.getMainLooper()){
			new Builder(activity)
					.setText(text.toString())
					.setDuration(durationMs)
					.show();
		}else{
			Toast.makeText(context, text, durationMs>=DURATION_LONG ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
		}
	}

	@Nullable
	private static Activity findAttachedActivity(@Nullable Context context){
		Context cur=context;
		while(cur instanceof ContextWrapper){
			if(cur instanceof Activity a){
				if(!a.isFinishing() && !a.isDestroyed() && a.getWindow()!=null && a.getWindow().getDecorView().getWindowToken()!=null)
					return a;
				return null;
			}
			cur=((ContextWrapper) cur).getBaseContext();
		}
		return null;
	}

	public void show(){
		Activity activity=findAttachedActivity(context);
		if(activity==null)
			return;
		Snackbar currentSnackbar=getCurrent();
		if(currentSnackbar!=null)
			currentSnackbar.dismiss();
		setCurrent(this);
		WindowManager.LayoutParams lp=new WindowManager.LayoutParams(
				WindowManager.LayoutParams.LAST_APPLICATION_WINDOW,
				WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
				PixelFormat.TRANSLUCENT);
		lp.width=ViewGroup.LayoutParams.WRAP_CONTENT;
		lp.height=ViewGroup.LayoutParams.WRAP_CONTENT;
		lp.gravity=Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
		lp.x=0;
		lp.y=bottomOffset;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
			// Fit inside system bars/cutouts and explicitly exclude IME so returning from
			// Compose while the keyboard is closing never pushes the toast up the screen.
			lp.setFitInsetsTypes(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars() | WindowInsets.Type.displayCutout());
			lp.setFitInsetsSides(WindowInsets.Side.all());
			lp.setFitInsetsIgnoringVisibility(false);
		}
		windowLayoutParams=lp;
		WindowManager wm=context.getSystemService(WindowManager.class);
		try{
			wm.addView(windowView, lp);
		}catch(WindowManager.BadTokenException ignored){
			if(getCurrent()==this)
				setCurrent(null);
			return;
		}
		playShowAnimation();
	}

	public void showInView(FrameLayout container){
		containerView=container;
		Snackbar currentSnackbar=getCurrent();
		if(currentSnackbar!=null)
			currentSnackbar.dismiss();
		setCurrent(this);
		FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
		lp.bottomMargin=bottomOffset;
		lp.gravity=Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
		container.addView(windowView, lp);
		playShowAnimation();
	}

	private void playShowAnimation(){
		contentView.setAlpha(0f);
		contentView.setTranslationY(V.dp(12));
		windowView.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
			@Override
			public boolean onPreDraw(){
				windowView.getViewTreeObserver().removeOnPreDrawListener(this);

				AnimatorSet set=new AnimatorSet();
				set.playTogether(
						ObjectAnimator.ofFloat(contentView, View.TRANSLATION_Y, V.dp(12), 0f),
						ObjectAnimator.ofFloat(contentView, View.ALPHA, 0f, 1f)
				);
				set.setInterpolator(AnimationUtils.loadInterpolator(context, R.interpolator.m3_sys_motion_easing_standard_decelerate));
				set.setDuration(240);
				set.addListener(new AnimatorListenerAdapter(){
					@Override
					public void onAnimationEnd(Animator animation){
						currentAnim=null;
					}
				});
				currentAnim=set;
				set.start();

				return true;
			}
		});
		if(!persistent)
			windowView.postDelayed(dismissRunnable, duration);
	}

	private void disableTouchEvents(){
		if(containerView==null){
			if(windowView.isAttachedToWindow()){
				windowLayoutParams.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
				context.getSystemService(WindowManager.class).updateViewLayout(windowView, windowLayoutParams);
			}
		}else{
			ignoreTouchEvents=true;
		}
	}

	public void setDismissListener(Runnable dismissListener){
		this.dismissListener=dismissListener;
	}

	public void dismiss(){
		if(getCurrent()==this)
			setCurrent(null);
		if(currentAnim!=null){
			currentAnim.cancel();
		}
		disableTouchEvents();
		if(dismissListener!=null){
			dismissListener.run();
			dismissListener=null;
		}
		windowView.removeCallbacks(dismissRunnable);
		AnimatorSet anim=new AnimatorSet();
		anim.playTogether(
				ObjectAnimator.ofFloat(contentView, View.ALPHA, 0f),
				ObjectAnimator.ofFloat(contentView, View.TRANSLATION_Y, V.dp(8))
		);
		anim.setInterpolator(CubicBezierInterpolator.DEFAULT);
		anim.setDuration(180);
		anim.addListener(new AnimatorListenerAdapter(){
			@Override
			public void onAnimationEnd(Animator animation){
				dismissImmediately();
			}
		});
		anim.start();
	}

	public void dismissImmediately(){
		if(getCurrent()==this)
			setCurrent(null);
		if(dismissListener!=null){
			dismissListener.run();
			dismissListener=null;
		}
		if(containerView!=null){
			containerView.removeView(windowView);
		}else if(windowView.isAttachedToWindow()){
			WindowManager wm=context.getSystemService(WindowManager.class);
			wm.removeView(windowView);
		}
	}

	private void dismissByGesture(float velocityX, boolean toRight){
		if(getCurrent()==this)
			setCurrent(null);
		dismissedByGesture=true;
		disableTouchEvents();
		if(dismissListener!=null){
			dismissListener.run();
			dismissListener=null;
		}
		SpringAnimation anim=new SpringAnimation(contentView, DynamicAnimation.TRANSLATION_X, toRight ? contentView.getWidth()*2 : contentView.getWidth()*(-1.5f));
		anim.setStartVelocity(velocityX);
		anim.getSpring().setStiffness(SpringForce.STIFFNESS_LOW);
		anim.getSpring().setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY);
		anim.addEndListener((animation, canceled, value, velocity)->dismissImmediately());
		anim.start();
	}

	private Snackbar getCurrent(){
		if(containerView!=null)
			return (Snackbar) containerView.getTag(R.id.current_snackbar);
		return current;
	}

	private void setCurrent(Snackbar sb){
		if(containerView!=null)
			containerView.setTag(R.id.current_snackbar, sb);
		else
			current=sb;
	}

	public static class Builder{
		private final Context context;
		private String text;
		private String action;
		private Runnable onActionClick;
		private int bottomOffset;
		private boolean persistent;
		private int duration=DURATION_LONG;
		private boolean compactAvoidFab;

		public Builder(Context context){
			this.context=context;
		}

		public Builder setText(String text){
			this.text=text;
			return this;
		}

		public Builder setText(@StringRes int res){
			text=context.getString(res);
			return this;
		}

		public Builder setAction(String action, Runnable onActionClick){
			this.action=action;
			this.onActionClick=onActionClick;
			return this;
		}

		public Builder setAction(@StringRes int action, Runnable onActionClick){
			this.action=context.getString(action);
			this.onActionClick=onActionClick;
			return this;
		}

		public Builder setBottomOffset(int offset){
			bottomOffset=offset;
			return this;
		}

		// MAMMUT: compact bottom-centered pill layout whose width stays clear of the 56dp
		// navigation FAB on either side so it never overlaps or intercepts FAB touches.
		public Builder setCompactAvoidFab(boolean fabOnLeft){
			this.compactAvoidFab=true;
			return this;
		}

		public Snackbar create(){
			return new Snackbar(context, text, action, onActionClick, bottomOffset, persistent, duration, compactAvoidFab);
		}

		public void show(){
			create().show();
		}

		public Builder setPersistent(){
			persistent=true;
			return this;
		}

		// MAMMUT: G2 — the undo-after-publish window needs a longer, fixed on-screen time
		// than the default 4 seconds; ignored for persistent snackbars.
		public Builder setDuration(int duration){
			this.duration=duration;
			return this;
		}
	}

	/**
	 * Pure geometry for bottom-centered Mammut toasts/snackbars (unit-testable on the JVM).
	 * Every toast is centered horizontally at the bottom; compact FAB-avoiding toasts cap their
	 * width symmetrically so the centered pill clears the 56dp navigation FAB (+ 16dp edge margin
	 * + 12dp gap = 84dp reserve) regardless of whether the FAB is on the left or right.
	 */
	public static final class CompactLayout{
		public static final int OUTER_MARGIN_DP=16;
		public static final int FAB_SIZE_DP=56;
		public static final int FAB_GAP_DP=12;
		public static final int FAB_RESERVE_DP=OUTER_MARGIN_DP+FAB_SIZE_DP+FAB_GAP_DP;
		public static final int MAX_COMPACT_WIDTH_DP=240;
		public static final int MAX_STANDARD_WIDTH_DP=400;
		public static final int FAB_VERTICAL_CENTER_OFFSET_DP=6;

		public final int gravity;
		public final int maxWidthPx;

		private CompactLayout(int gravity, int maxWidthPx){
			this.gravity=gravity;
			this.maxWidthPx=maxWidthPx;
		}

		public static CompactLayout compute(boolean compactAvoidFab, int screenWidthPx, float density){
			int gravity=Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
			int outerMarginsPx=Math.round(OUTER_MARGIN_DP*2*density);
			int maxUsablePx=Math.max(0, screenWidthPx-outerMarginsPx);
			int maxWidthPx;
			if(compactAvoidFab){
				int fabReservesBothSidesPx=Math.round(FAB_RESERVE_DP*2*density);
				int symmetricAvailablePx=Math.max(0, screenWidthPx-fabReservesBothSidesPx);
				int preferredCompactPx=Math.round(MAX_COMPACT_WIDTH_DP*density);
				maxWidthPx=Math.min(maxUsablePx, Math.min(symmetricAvailablePx, preferredCompactPx));
			}else{
				int preferredStandardPx=Math.round(MAX_STANDARD_WIDTH_DP*density);
				maxWidthPx=Math.min(maxUsablePx, preferredStandardPx);
			}
			return new CompactLayout(gravity, maxWidthPx);
		}
	}

	private class WindowFrameLayout extends FrameLayout{
		public WindowFrameLayout(@NonNull Context context){
			super(context);
		}

		@Override
		protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec){
			if(maxContentWidthPx>0){
				int maxWindowWidth=maxContentWidthPx+V.dp(CompactLayout.OUTER_MARGIN_DP*2);
				int specSize=MeasureSpec.getSize(widthMeasureSpec);
				int specMode=MeasureSpec.getMode(widthMeasureSpec);
				if(specMode==MeasureSpec.UNSPECIFIED || specSize>maxWindowWidth){
					widthMeasureSpec=MeasureSpec.makeMeasureSpec(maxWindowWidth, MeasureSpec.AT_MOST);
				}
			}
			super.onMeasure(widthMeasureSpec, heightMeasureSpec);
		}

		@Override
		public boolean dispatchTouchEvent(MotionEvent ev){
			return ignoreTouchEvents || super.dispatchTouchEvent(ev);
		}

		@Override
		public boolean onInterceptTouchEvent(MotionEvent ev){
			return gestureDetector.onTouchEvent(ev) || super.onInterceptTouchEvent(ev);
		}

		@Override
		public boolean onTouchEvent(MotionEvent ev){
			boolean detectorResult=gestureDetector.onTouchEvent(ev);
			int action=ev.getAction();
			if(action==MotionEvent.ACTION_DOWN){
				if(containerView!=null)
					containerView.requestDisallowInterceptTouchEvent(true);
				if(!persistent)
					windowView.removeCallbacks(dismissRunnable);
				return true;
			}else if(!dismissedByGesture && (action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL)){
				float transX=contentView.getTranslationX();
				if(transX!=0){
					if(Math.abs(transX)>contentView.getWidth()/3f){
						dismissedByGesture=true;
						dismissByGesture(0, transX>0);
						return true;
					}else{
						AnimatorSet set=new AnimatorSet();
						set.playTogether(
								ObjectAnimator.ofFloat(contentView, View.TRANSLATION_X, 0),
								ObjectAnimator.ofFloat(contentView, View.ALPHA, 1)
						);
						set.setInterpolator(CubicBezierInterpolator.DEFAULT);
						set.setDuration(200);
						currentAnim=set;
						set.addListener(new AnimatorListenerAdapter(){
							@Override
							public void onAnimationEnd(Animator animation){
								currentAnim=null;
							}
						});
						set.start();
					}
				}
				if(!persistent)
					windowView.postDelayed(dismissRunnable, duration);
				swipeDistance=0;
			}
			return detectorResult || super.onTouchEvent(ev);
		}
	}
}
