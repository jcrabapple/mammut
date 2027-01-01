package org.joinmastodon.android.ui.utils;

import android.app.Activity;
import android.graphics.Insets;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

/**
 * Platform compatibility helpers for system UI visibility, edge-to-edge overlays,
 * and {@link WindowInsets} access.
 *
 * <p>Uses API 30+ ({@link Build.VERSION_CODES#R}) {@link WindowInsetsController},
 * {@link Window#setDecorFitsSystemWindows(boolean)},
 * {@link WindowManager.LayoutParams#setFitInsetsTypes(int)}, and
 * {@link WindowInsets.Type} / {@link WindowInsets.Builder} when available, while isolating
 * deprecated {@code SYSTEM_UI_FLAG_*} and legacy {@link WindowInsets} fallbacks strictly
 * behind {@code SDK_INT < R} guards.
 */
public final class SystemUiCompat{
	private SystemUiCompat(){}

	/**
	 * Immutable, API 23-safe container for left/top/right/bottom inset values.
	 */
	public static final class EdgeInsets{
		public static final EdgeInsets NONE=new EdgeInsets(0, 0, 0, 0);

		public final int left;
		public final int top;
		public final int right;
		public final int bottom;

		public EdgeInsets(int left, int top, int right, int bottom){
			this.left=left;
			this.top=top;
			this.right=right;
			this.bottom=bottom;
		}

		@Override
		public boolean equals(Object o){
			if(this==o)
				return true;
			if(!(o instanceof EdgeInsets that))
				return false;
			return left==that.left && top==that.top && right==that.right && bottom==that.bottom;
		}

		@Override
		public int hashCode(){
			int result=left;
			result=31*result+top;
			result=31*result+right;
			result=31*result+bottom;
			return result;
		}

		@NonNull
		@Override
		public String toString(){
			return "EdgeInsets{left="+left+", top="+top+", right="+right+", bottom="+bottom+"}";
		}
	}

	@NonNull
	public static EdgeInsets getSystemBarInsets(@Nullable WindowInsets insets){
		if(insets==null)
			return EdgeInsets.NONE;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
			Insets systemBars=insets.getInsets(WindowInsets.Type.systemBars());
			return new EdgeInsets(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
		}
		return getLegacySystemBarInsets(insets);
	}

	public static int getSystemBarInsetTop(@Nullable WindowInsets insets){
		return getSystemBarInsets(insets).top;
	}

	public static int getSystemBarInsetBottom(@Nullable WindowInsets insets){
		return getSystemBarInsets(insets).bottom;
	}

	@NonNull
	public static EdgeInsets getTappableElementInsets(@Nullable WindowInsets insets){
		if(insets==null || !supportsTappableElementInsets(Build.VERSION.SDK_INT))
			return EdgeInsets.NONE;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
			Insets tappable=insets.getInsets(WindowInsets.Type.tappableElement());
			return new EdgeInsets(tappable.left, tappable.top, tappable.right, tappable.bottom);
		}
		return getLegacyTappableElementInsets(insets);
	}

	public static boolean isGestureNavigation(@Nullable WindowInsets insets){
		if(insets==null || !supportsTappableElementInsets(Build.VERSION.SDK_INT))
			return false;
		return isGestureNavigationFromTappableBottom(getTappableElementInsets(insets).bottom);
	}

	public static int getGestureNavigationBottomInset(@Nullable WindowInsets insets){
		if(insets==null || !isGestureNavigation(insets))
			return 0;
		return getSystemBarInsetBottom(insets);
	}

	@NonNull
	public static EdgeInsets getStableSystemBarInsets(@Nullable WindowInsets insets){
		if(insets==null)
			return EdgeInsets.NONE;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
			Insets stable=insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars());
			return new EdgeInsets(stable.left, stable.top, stable.right, stable.bottom);
		}
		return getLegacyStableSystemBarInsets(insets);
	}

	@Nullable
	public static WindowInsets replaceSystemBarInsets(@Nullable WindowInsets insets, int left, int top, int right, int bottom){
		if(insets==null)
			return null;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
			return new WindowInsets.Builder(insets)
					.setInsets(WindowInsets.Type.systemBars(), Insets.of(left, top, right, bottom))
					.build();
		}
		return replaceLegacySystemBarInsets(insets, left, top, right, bottom);
	}

	@Nullable
	public static WindowInsets consumeSystemBarInsets(@Nullable WindowInsets insets){
		if(insets==null)
			return null;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
			return WindowInsets.CONSUMED;
		}
		return consumeLegacySystemBarInsets(insets);
	}

	@Nullable
	public static WindowInsets consumeStableSystemBarInsets(@Nullable WindowInsets insets){
		if(insets==null)
			return null;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
			return WindowInsets.CONSUMED;
		}
		return consumeLegacyStableSystemBarInsets(insets);
	}

	public static void configureEdgeToEdgeOverlay(@Nullable View windowView, @Nullable WindowManager.LayoutParams wlp){
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
			if(wlp!=null)
				wlp.setFitInsetsTypes(0);
		}else if(windowView!=null){
			configureLegacyEdgeToEdgeOverlay(windowView);
		}
	}

	public static void setImmersiveSystemBars(@Nullable View attachedView, boolean hidden){
		if(attachedView==null)
			return;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
			WindowInsetsController controller=attachedView.getWindowInsetsController();
			if(controller==null)
				return;
			controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
			if(hidden)
				controller.hide(WindowInsets.Type.systemBars());
			else
				controller.show(WindowInsets.Type.systemBars());
		}else{
			setLegacyImmersiveSystemBars(attachedView, hidden);
		}
	}

	public static void copyLightSystemBarAppearance(@Nullable Activity sourceActivity, @Nullable View targetOverlayView){
		if(sourceActivity==null || targetOverlayView==null)
			return;
		Window sourceWindow=sourceActivity.getWindow();
		if(sourceWindow==null)
			return;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
			WindowInsetsController sourceController=sourceWindow.getInsetsController();
			WindowInsetsController targetController=targetOverlayView.getWindowInsetsController();
			if(sourceController==null || targetController==null)
				return;
			int lightMask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
					| WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
			int appearance=extractLightSystemBarsAppearance(sourceController.getSystemBarsAppearance());
			targetController.setSystemBarsAppearance(appearance, lightMask);
		}else{
			copyLegacyLightSystemBarAppearance(sourceWindow, targetOverlayView);
		}
	}

	public static void configureDarkEdgeToEdgeDialog(@Nullable Window window){
		if(window==null)
			return;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
			window.setDecorFitsSystemWindows(false);
			WindowInsetsController controller=window.getInsetsController();
			if(controller!=null){
				controller.setSystemBarsAppearance(
						0,
						WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
								| WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
				);
			}
		}else{
			configureLegacyDarkEdgeToEdgeDialog(window);
		}
	}

	public static void clearLightNavigationBar(@Nullable Window window){
		if(window==null)
			return;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
			WindowInsetsController controller=window.getInsetsController();
			if(controller!=null){
				controller.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
			}
		}else{
			clearLegacyLightNavigationBar(window);
		}
	}

	public static void configureThemeTransitionOverlay(@Nullable Activity sourceActivity, @Nullable View overlayView, @Nullable WindowManager.LayoutParams lp){
		if(lp==null)
			return;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
			lp.setFitInsetsTypes(0);
			if(sourceActivity==null || overlayView==null)
				return;
			if(overlayView.isAttachedToWindow()){
				copyLightSystemBarAppearance(sourceActivity, overlayView);
			}else{
				overlayView.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
					@Override
					public void onViewAttachedToWindow(@NonNull View v){
						v.removeOnAttachStateChangeListener(this);
						copyLightSystemBarAppearance(sourceActivity, v);
					}

					@Override
					public void onViewDetachedFromWindow(@NonNull View v){
						v.removeOnAttachStateChangeListener(this);
					}
				});
			}
		}else{
			configureLegacyThemeTransitionOverlay(sourceActivity, lp);
		}
	}

	static boolean useInsetsController(int sdkInt){
		return sdkInt>=Build.VERSION_CODES.R;
	}

	static boolean useWindowInsetsTypeApi(int sdkInt){
		return sdkInt>=Build.VERSION_CODES.R;
	}

	static boolean supportsTappableElementInsets(int sdkInt){
		return sdkInt>=Build.VERSION_CODES.Q;
	}

	static boolean isGestureNavigationFromTappableBottom(int tappableBottom){
		return tappableBottom==0;
	}

	static int computeGestureNavigationBottomInset(int sdkInt, int tappableBottom, int systemBarBottom){
		return supportsTappableElementInsets(sdkInt) && isGestureNavigationFromTappableBottom(tappableBottom)
				? systemBarBottom
				: 0;
	}

	static int extractLightSystemBarsAppearance(int sourceAppearance){
		int lightMask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
				| WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
		return sourceAppearance & lightMask;
	}

	@SuppressWarnings("deprecation")
	static int computeLegacyEdgeToEdgeOverlayFlags(){
		return View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
				| View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
				| View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
	}

	@SuppressWarnings("deprecation")
	static int computeLegacyImmersiveFlags(int currentFlags, boolean hidden){
		int immersiveFlags=View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
				| View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
				| View.SYSTEM_UI_FLAG_FULLSCREEN;
		return hidden ? (currentFlags | immersiveFlags) : (currentFlags & ~immersiveFlags);
	}

	@SuppressWarnings("deprecation")
	static int computeLegacyCopiedLightFlags(int currentTargetFlags, int sourceFlags){
		int lightFlags=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
		return currentTargetFlags | (sourceFlags & lightFlags);
	}

	@SuppressWarnings("deprecation")
	static int computeLegacyDarkDialogFlags(int currentFlags){
		int flags=currentFlags
				| View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
				| View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
				| View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
		return flags & ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
	}

	@SuppressWarnings("deprecation")
	static int computeLegacyClearLightNavigationBarFlags(int currentFlags){
		return currentFlags & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
	}

	@SuppressWarnings("deprecation")
	static int computeLegacyThemeTransitionFlags(int sourceWindowSystemUiVisibility){
		int baseFlags=View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
				| View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
				| View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
		int lightFlags=View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
		return baseFlags | (sourceWindowSystemUiVisibility & lightFlags);
	}

	@SuppressWarnings("deprecation")
	private static void configureLegacyEdgeToEdgeOverlay(@NonNull View windowView){
		windowView.setSystemUiVisibility(computeLegacyEdgeToEdgeOverlayFlags());
	}

	@SuppressWarnings("deprecation")
	private static void setLegacyImmersiveSystemBars(@NonNull View attachedView, boolean hidden){
		attachedView.setSystemUiVisibility(computeLegacyImmersiveFlags(attachedView.getSystemUiVisibility(), hidden));
	}

	@SuppressWarnings("deprecation")
	private static void copyLegacyLightSystemBarAppearance(@NonNull Window sourceWindow, @NonNull View targetOverlayView){
		int sourceFlags=sourceWindow.getDecorView().getSystemUiVisibility();
		targetOverlayView.setSystemUiVisibility(computeLegacyCopiedLightFlags(targetOverlayView.getSystemUiVisibility(), sourceFlags));
	}

	@SuppressWarnings("deprecation")
	private static void configureLegacyDarkEdgeToEdgeDialog(@NonNull Window window){
		View decor=window.getDecorView();
		decor.setSystemUiVisibility(computeLegacyDarkDialogFlags(decor.getSystemUiVisibility()));
	}

	@SuppressWarnings("deprecation")
	private static void clearLegacyLightNavigationBar(@NonNull Window window){
		View decor=window.getDecorView();
		decor.setSystemUiVisibility(computeLegacyClearLightNavigationBarFlags(decor.getSystemUiVisibility()));
	}

	@SuppressWarnings("deprecation")
	private static void configureLegacyThemeTransitionOverlay(@Nullable Activity sourceActivity, @NonNull WindowManager.LayoutParams lp){
		int sourceFlags=0;
		if(sourceActivity!=null){
			Window sourceWindow=sourceActivity.getWindow();
			if(sourceWindow!=null)
				sourceFlags=sourceWindow.getDecorView().getWindowSystemUiVisibility();
		}
		lp.systemUiVisibility=computeLegacyThemeTransitionFlags(sourceFlags);
	}

	@NonNull
	@SuppressWarnings("deprecation")
	private static EdgeInsets getLegacySystemBarInsets(@NonNull WindowInsets insets){
		return new EdgeInsets(
				insets.getSystemWindowInsetLeft(),
				insets.getSystemWindowInsetTop(),
				insets.getSystemWindowInsetRight(),
				insets.getSystemWindowInsetBottom()
		);
	}

	@NonNull
	@RequiresApi(Build.VERSION_CODES.Q)
	@SuppressWarnings("deprecation")
	private static EdgeInsets getLegacyTappableElementInsets(@NonNull WindowInsets insets){
		Insets tappable=insets.getTappableElementInsets();
		return new EdgeInsets(tappable.left, tappable.top, tappable.right, tappable.bottom);
	}

	@NonNull
	@SuppressWarnings("deprecation")
	private static EdgeInsets getLegacyStableSystemBarInsets(@NonNull WindowInsets insets){
		return new EdgeInsets(
				insets.getStableInsetLeft(),
				insets.getStableInsetTop(),
				insets.getStableInsetRight(),
				insets.getStableInsetBottom()
		);
	}

	@NonNull
	@SuppressWarnings("deprecation")
	private static WindowInsets replaceLegacySystemBarInsets(@NonNull WindowInsets insets, int left, int top, int right, int bottom){
		return insets.replaceSystemWindowInsets(left, top, right, bottom);
	}

	@NonNull
	@SuppressWarnings("deprecation")
	private static WindowInsets consumeLegacySystemBarInsets(@NonNull WindowInsets insets){
		return insets.consumeSystemWindowInsets();
	}

	@NonNull
	@SuppressWarnings("deprecation")
	private static WindowInsets consumeLegacyStableSystemBarInsets(@NonNull WindowInsets insets){
		return insets.consumeStableInsets();
	}
}
