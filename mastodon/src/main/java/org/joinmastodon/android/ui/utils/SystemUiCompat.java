package org.joinmastodon.android.ui.utils;

import android.app.Activity;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Platform compatibility helpers for system UI visibility and edge-to-edge overlays.
 *
 * <p>Uses API 30+ ({@link Build.VERSION_CODES#R}) {@link WindowInsetsController},
 * {@link Window#setDecorFitsSystemWindows(boolean)}, and
 * {@link WindowManager.LayoutParams#setFitInsetsTypes(int)} when available, while isolating
 * deprecated {@code SYSTEM_UI_FLAG_*} fallbacks strictly behind {@code SDK_INT < R} guards.
 */
public final class SystemUiCompat{
	private SystemUiCompat(){}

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
}
