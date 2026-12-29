package org.joinmastodon.android.utils;

import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Platform compatibility helpers for requesting and abandoning media audio focus.
 *
 * <p>Uses API 26+ ({@link Build.VERSION_CODES#O}) {@link AudioFocusRequest} with
 * {@link AudioAttributes} when available, while isolating deprecated
 * {@link AudioManager#requestAudioFocus(AudioManager.OnAudioFocusChangeListener, int, int)} and
 * {@link AudioManager#abandonAudioFocus(AudioManager.OnAudioFocusChangeListener)} fallbacks
 * strictly behind {@code SDK_INT < O} guards.
 */
public final class AudioFocusCompat{
	private AudioFocusCompat(){}

	/**
	 * Opaque immutable handle representing an active audio focus request.
	 */
	public static final class FocusHandle{
		@Nullable
		final AudioFocusRequest request;
		@Nullable
		final AudioManager.OnAudioFocusChangeListener listener;

		FocusHandle(@Nullable AudioFocusRequest request, @Nullable AudioManager.OnAudioFocusChangeListener listener){
			this.request=request;
			this.listener=listener;
		}
	}

	@Nullable
	public static FocusHandle requestMediaFocus(
			@Nullable AudioManager audioManager,
			@Nullable AudioManager.OnAudioFocusChangeListener listener,
			int contentType,
			boolean overlayMedia
	){
		if(audioManager==null || listener==null)
			return null;
		int focusGain=resolveFocusGain(overlayMedia);
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.O){
			AudioAttributes attributes=new AudioAttributes.Builder()
					.setUsage(AudioAttributes.USAGE_MEDIA)
					.setContentType(contentType)
					.build();
			// Keep acceptsDelayedFocusGain(false) and willPauseWhenDucked(false) at their API 26 defaults
			// so existing manual ducking and pause handlers preserve identical behavior.
			AudioFocusRequest request=new AudioFocusRequest.Builder(focusGain)
					.setAudioAttributes(attributes)
					.setOnAudioFocusChangeListener(listener)
					.build();
			audioManager.requestAudioFocus(request);
			return new FocusHandle(request, null);
		}
		requestLegacyFocus(audioManager, listener, focusGain);
		return new FocusHandle(null, listener);
	}

	public static void abandonFocus(@Nullable AudioManager audioManager, @Nullable FocusHandle handle){
		if(audioManager==null || handle==null)
			return;
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.O){
			if(handle.request!=null)
				audioManager.abandonAudioFocusRequest(handle.request);
		}else if(handle.listener!=null){
			abandonLegacyFocus(audioManager, handle.listener);
		}
	}

	static boolean useAudioFocusRequestApi(int sdkInt){
		return sdkInt>=Build.VERSION_CODES.O;
	}

	static int resolveFocusGain(boolean overlayMedia){
		return overlayMedia ? AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK : AudioManager.AUDIOFOCUS_GAIN;
	}

	@SuppressWarnings("deprecation")
	private static void requestLegacyFocus(
			@NonNull AudioManager audioManager,
			@NonNull AudioManager.OnAudioFocusChangeListener listener,
			int focusGain
	){
		audioManager.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, focusGain);
	}

	@SuppressWarnings("deprecation")
	private static void abandonLegacyFocus(
			@NonNull AudioManager audioManager,
			@NonNull AudioManager.OnAudioFocusChangeListener listener
	){
		audioManager.abandonAudioFocus(listener);
	}
}
