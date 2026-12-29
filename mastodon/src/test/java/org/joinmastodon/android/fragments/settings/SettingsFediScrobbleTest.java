package org.joinmastodon.android.fragments.settings;

import org.joinmastodon.android.fragments.settings.SettingsFediScrobbleFragment.InstanceSettingState;
import org.joinmastodon.android.fragments.settings.SettingsFediScrobbleFragment.InstanceSettingStatus;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class SettingsFediScrobbleTest{
	@Test
	public void emptyOrWhitespaceResolvesToDefault(){
		assertDefault(SettingsFediScrobbleFragment.resolveInstanceSetting(null));
		assertDefault(SettingsFediScrobbleFragment.resolveInstanceSetting(""));
		assertDefault(SettingsFediScrobbleFragment.resolveInstanceSetting("   "));
	}

	@Test
	public void validPublicHttpsOriginsResolveToNormalizedOrigin(){
		InstanceSettingState simple=SettingsFediScrobbleFragment.resolveInstanceSetting("https://scrobble.snakepit.us/");
		assertEquals(InstanceSettingStatus.CUSTOM_VALID, simple.status);
		assertEquals("https://scrobble.snakepit.us", simple.normalizedOrigin);
		assertEquals("https://scrobble.snakepit.us/", simple.rawValue);

		InstanceSettingState upperWithPortAndDot=SettingsFediScrobbleFragment.resolveInstanceSetting("  https://SCROBBLE.SNAKEPIT.US:8443/.  ");
		assertEquals(InstanceSettingStatus.CUSTOM_VALID, upperWithPortAndDot.status);
		assertEquals("https://scrobble.snakepit.us:8443", upperWithPortAndDot.normalizedOrigin);

		InstanceSettingState upperWithPortAndTrailingHostDot=SettingsFediScrobbleFragment.resolveInstanceSetting("https://SCROBBLE.SNAKEPIT.US.:8443/");
		assertEquals(InstanceSettingStatus.CUSTOM_VALID, upperWithPortAndTrailingHostDot.status);
		assertEquals("https://scrobble.snakepit.us:8443", upperWithPortAndTrailingHostDot.normalizedOrigin);
	}

	@Test
	public void invalidOrLegacyPrivateOriginsResolveToCustomInvalid(){
		String[] invalidUrls={
				"http://scrobble.snakepit.us",
				"https://127.0.0.1:8443",
				"https://192.168.1.10",
				"https://[::1]",
				"https://localhost",
				"https://server.local",
				"https://router",
				"https://nas.internal"
		};
		for(String url:invalidUrls){
			InstanceSettingState state=SettingsFediScrobbleFragment.resolveInstanceSetting("  "+url+"  ");
			assertEquals("Expected CUSTOM_INVALID for "+url, InstanceSettingStatus.CUSTOM_INVALID, state.status);
			assertNull(state.normalizedOrigin);
			assertEquals(url, state.rawValue);
		}
	}

	private static void assertDefault(InstanceSettingState state){
		assertEquals(InstanceSettingStatus.DEFAULT, state.status);
		assertNull(state.normalizedOrigin);
		assertEquals("", state.rawValue);
	}
}
