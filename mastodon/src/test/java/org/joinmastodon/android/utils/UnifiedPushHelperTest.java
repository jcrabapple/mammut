package org.joinmastodon.android.utils;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import org.joinmastodon.android.api.gson.IsoInstantTypeAdapter;
import org.joinmastodon.android.api.gson.IsoLocalDateTypeAdapter;
import org.joinmastodon.android.model.Application;
import org.joinmastodon.android.model.Instance;
import org.joinmastodon.android.model.InstanceV2;
import org.junit.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/**
 * Unit tests for Mastodon 5.0 VAPID public key parsing ({@code /api/v2/instance}
 * {@code configuration.vapid.public_key}) and UnifiedPush key resolution.
 */
public class UnifiedPushHelperTest{

	private static final Gson GSON=new GsonBuilder()
			.setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
			.registerTypeAdapter(Instant.class, new IsoInstantTypeAdapter())
			.registerTypeAdapter(LocalDate.class, new IsoLocalDateTypeAdapter())
			.create();

	@Test
	public void deserializesVapidPublicKeyFromMastodon5InstanceV2(){
		String json="{"
				+"\"domain\":\"mastodon.social\","
				+"\"title\":\"Mastodon\","
				+"\"description\":\"Server\","
				+"\"version\":\"5.0.0\","
				+"\"registrations\":{\"enabled\":true},"
				+"\"api_versions\":{\"mastodon\":12},"
				+"\"configuration\":{\"vapid\":{\"public_key\":\"BCk-instance-key-1234==\"}}"
				+"}";
		InstanceV2 inst=GSON.fromJson(json, InstanceV2.class);
		assertNotNull(inst.configuration);
		assertNotNull(inst.configuration.vapid);
		assertEquals("BCk-instance-key-1234==", inst.getVapidPublicKey());
		assertEquals(12L, inst.getApiVersion());
	}

	@Test
	public void resolvesInstanceVapidKeyWhenApplicationKeyRemovedInMastodon5(){
		InstanceV2 inst=instanceWithVapid("BCk-instance-key-50==");
		Application app=new Application();
		app.name="Mammut";
		app.vapidKey=null;

		assertEquals("BCk-instance-key-50", UnifiedPushHelper.resolveVapidKey(inst, app));
	}

	@Test
	public void prefersInstanceVapidKeyOverLegacyApplicationKey(){
		InstanceV2 inst=instanceWithVapid("  BCk-new-instance-key=  ");
		Application app=new Application();
		app.vapidKey="BCk-old-app-key==";

		assertEquals("BCk-new-instance-key", UnifiedPushHelper.resolveVapidKey(inst, app));
	}

	@Test
	public void fallsBackToLegacyApplicationKeyForPre43Instances(){
		InstanceV2 inst=new InstanceV2();
		inst.configuration=new Instance.Configuration();
		Application app=new Application();
		app.vapidKey="BCk-legacy-app-key==";

		assertEquals("BCk-legacy-app-key", UnifiedPushHelper.resolveVapidKey(inst, app));
		assertEquals("BCk-legacy-app-key", UnifiedPushHelper.resolveVapidKey(null, app));
	}

	@Test
	public void returnsNullWhenNeitherInstanceNorAppProvidesVapidKey(){
		InstanceV2 blankInst=instanceWithVapid("   ");
		Application blankApp=new Application();
		blankApp.vapidKey="   ";

		assertNull(UnifiedPushHelper.resolveVapidKey(null, null));
		assertNull(UnifiedPushHelper.resolveVapidKey(blankInst, blankApp));
	}

	private static InstanceV2 instanceWithVapid(String publicKey){
		InstanceV2 inst=new InstanceV2();
		inst.configuration=new Instance.Configuration();
		inst.configuration.vapid=new Instance.VapidConfiguration();
		inst.configuration.vapid.publicKey=publicKey;
		return inst;
	}
}
