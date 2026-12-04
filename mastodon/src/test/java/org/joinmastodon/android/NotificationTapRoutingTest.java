package org.joinmastodon.android;

import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Notification;
import org.joinmastodon.android.model.NotificationType;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Regression tests for notification shade tap routing:
 * ensures {@link NotificationTapActivity} runs in its own isolated, non-recent task
 * (preventing Android's {@code FLAG_ACTIVITY_NEW_TASK} from coalescing into an existing
 * {@link MainActivity} task and silently resuming the Home timeline), and verifies
 * {@link MainActivity#canOpenNotification(Notification)} fallback behavior.
 */
public class NotificationTapRoutingTest{

	@Test
	public void notificationTapActivityManifestUsesIsolatedSingleInstanceTask() throws Exception{
		Path manifest=Paths.get("src/main/AndroidManifest.xml");
		if(!Files.exists(manifest))
			manifest=Paths.get("mastodon/src/main/AndroidManifest.xml");
		String xml=new String(Files.readAllBytes(manifest), StandardCharsets.UTF_8);

		Matcher m=Pattern.compile("<activity[^>]*android:name=\"\\.NotificationTapActivity\"[^>]*/?>", Pattern.DOTALL).matcher(xml);
		assertTrue("NotificationTapActivity declaration missing from AndroidManifest.xml", m.find());
		String tag=m.group();
		assertTrue("NotificationTapActivity must remain unexported", tag.contains("android:exported=\"false\""));
		assertTrue("NotificationTapActivity must use launchMode=\"singleInstance\"", tag.contains("android:launchMode=\"singleInstance\""));
		assertTrue("NotificationTapActivity must use empty taskAffinity so FLAG_ACTIVITY_NEW_TASK never skips onCreate", tag.contains("android:taskAffinity=\"\""));
		assertTrue("NotificationTapActivity must be excluded from recents", tag.contains("android:excludeFromRecents=\"true\""));
	}

	@Test
	public void canOpenNotificationValidatesPayloadAndSupportsFallback(){
		assertFalse(MainActivity.canOpenNotification(null));

		// Missing required fields fails validation -> falls back to Notifications tab
		Notification invalid=new Notification();
		assertFalse(MainActivity.canOpenNotification(invalid));

		// System notification with neither status nor account -> falls back to Notifications tab
		Notification systemOnly=new Notification();
		systemOnly.id="100";
		systemOnly.type=NotificationType.SEVERED_RELATIONSHIPS;
		systemOnly.createdAt=Instant.now();
		assertFalse(MainActivity.canOpenNotification(systemOnly));

		// One-shot handoff preserves entry (both item and summary taps) until taken
		Notification follow=new Notification();
		follow.id="101";
		follow.type=NotificationType.FOLLOW;
		follow.createdAt=Instant.now();
		Account acc=new Account();
		acc.id="42";
		acc.username="alice";
		follow.account=acc;

		String token=MainActivity.NotificationHandoff.put("example.social_1", follow);
		MainActivity.NotificationHandoff.Entry taken=MainActivity.NotificationHandoff.take(token);
		assertNotNull(taken);
		assertNotNull(taken.notification);
		assertFalse(MainActivity.NotificationHandoff.take(token)!=null);

		String summaryToken=MainActivity.NotificationHandoff.put("example.social_1", null);
		MainActivity.NotificationHandoff.Entry summaryTaken=MainActivity.NotificationHandoff.take(summaryToken);
		assertNotNull(summaryTaken);
		assertFalse(MainActivity.canOpenNotification(summaryTaken.notification));
	}
}
