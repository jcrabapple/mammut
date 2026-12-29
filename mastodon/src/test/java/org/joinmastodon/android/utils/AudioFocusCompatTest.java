package org.joinmastodon.android.utils;

import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.Build;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AudioFocusCompatTest{

	@Test
	public void selectsAudioFocusRequestStartingAtApi26(){
		assertFalse(AudioFocusCompat.useAudioFocusRequestApi(Build.VERSION_CODES.M));
		assertFalse(AudioFocusCompat.useAudioFocusRequestApi(Build.VERSION_CODES.N));
		assertFalse(AudioFocusCompat.useAudioFocusRequestApi(Build.VERSION_CODES.N_MR1));
		assertTrue(AudioFocusCompat.useAudioFocusRequestApi(Build.VERSION_CODES.O));
		assertTrue(AudioFocusCompat.useAudioFocusRequestApi(Build.VERSION_CODES.O_MR1));
		assertTrue(AudioFocusCompat.useAudioFocusRequestApi(Build.VERSION_CODES.R));
		assertTrue(AudioFocusCompat.useAudioFocusRequestApi(35));
	}

	@Test
	public void resolvesFocusGainFromOverlayMediaPreference(){
		assertEquals(
				AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
				AudioFocusCompat.resolveFocusGain(true)
		);
		assertEquals(
				AudioManager.AUDIOFOCUS_GAIN,
				AudioFocusCompat.resolveFocusGain(false)
		);
	}

	@Test
	public void requestMediaFocusReturnsNullForNullAudioManagerOrListener(){
		AudioManager.OnAudioFocusChangeListener listener=focusChange->{};
		assertNull(AudioFocusCompat.requestMediaFocus(null, listener, AudioAttributes.CONTENT_TYPE_MUSIC, false));
		assertNull(AudioFocusCompat.requestMediaFocus(null, listener, AudioAttributes.CONTENT_TYPE_MOVIE, true));
		assertNull(AudioFocusCompat.requestMediaFocus(null, null, AudioAttributes.CONTENT_TYPE_MUSIC, false));
	}

	@Test
	public void abandonFocusSafelyIgnoresNullInputs(){
		AudioManager.OnAudioFocusChangeListener listener=focusChange->{};
		AudioFocusCompat.FocusHandle handle=new AudioFocusCompat.FocusHandle(null, listener);
		AudioFocusCompat.abandonFocus(null, null);
		AudioFocusCompat.abandonFocus(null, handle);
	}
}
