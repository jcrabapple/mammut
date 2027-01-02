package org.joinmastodon.android.fragments;

import com.squareup.otto.Subscribe;

import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class AccountRequestListHierarchyTest{

	@Test
	public void baseClassIsAbstractAndExtendsMastodonRecyclerFragment(){
		assertTrue(Modifier.isAbstract(BaseAccountRequestListFragment.class.getModifiers()));
		assertEquals(MastodonRecyclerFragment.class, BaseAccountRequestListFragment.class.getSuperclass());
	}

	@Test
	public void concreteFragmentsExtendBaseAndPreservePublicZeroArgConstructors() throws Exception{
		Class<?>[] fragments={
				FollowRequestsListFragment.class,
				NotificationRequestsFragment.class
		};
		for(Class<?> cls : fragments){
			assertEquals(BaseAccountRequestListFragment.class, cls.getSuperclass());
			assertFalse(cls.getSimpleName()+" must be concrete", Modifier.isAbstract(cls.getModifiers()));
			assertTrue(cls.getSimpleName()+" must be public", Modifier.isPublic(cls.getModifiers()));
			Constructor<?> ctor=cls.getConstructor();
			assertNotNull(ctor);
			assertTrue(Modifier.isPublic(ctor.getModifiers()));
		}
	}

	@Test
	public void subclassesDoNotRedeclareSharedFieldsOrMethods(){
		String[] sharedFields={"accountID", "maxID", "accountViewModels", "endMark", "adapter"};
		for(String fieldName : sharedFields){
			assertHasDeclaredField(BaseAccountRequestListFragment.class, fieldName);
			assertNoDeclaredField(FollowRequestsListFragment.class, fieldName);
			assertNoDeclaredField(NotificationRequestsFragment.class, fieldName);
		}
		assertNoDeclaredMethod(FollowRequestsListFragment.class, "onViewCreated");
		assertNoDeclaredMethod(NotificationRequestsFragment.class, "onViewCreated");
		assertNoDeclaredMethod(FollowRequestsListFragment.class, "onCreateFooterView");
		assertNoDeclaredMethod(NotificationRequestsFragment.class, "onCreateFooterView");
		assertNoDeclaredMethod(FollowRequestsListFragment.class, "doLoadData");
		assertNoDeclaredMethod(NotificationRequestsFragment.class, "doLoadData");
	}

	@Test
	public void eventBusLifecycleMatchesFragmentResponsibilities() throws Exception{
		assertNoDeclaredMethod(FollowRequestsListFragment.class, "onCreate");
		assertNoDeclaredMethod(FollowRequestsListFragment.class, "onDestroy");
		for(Method m : FollowRequestsListFragment.class.getDeclaredMethods()){
			assertFalse("FollowRequestsListFragment should not declare @Subscribe methods",
					m.isAnnotationPresent(Subscribe.class));
		}

		Method onResponded=NotificationRequestsFragment.class.getDeclaredMethod(
				"onNotificationRequestResponded",
				org.joinmastodon.android.events.NotificationRequestRespondedEvent.class
		);
		assertTrue(onResponded.isAnnotationPresent(Subscribe.class));
	}

	@Test
	public void unifiedRowLayoutReplacesDuplicateLayouts() throws Exception{
		assertFalse("item_follow_request.xml must be removed",
				Files.exists(resolveRes("src/main/res/layout/item_follow_request.xml")));
		assertFalse("item_notification_request.xml must be removed",
				Files.exists(resolveRes("src/main/res/layout/item_notification_request.xml")));

		String layout=readRes("src/main/res/layout/item_account_request.xml");
		assertTrue(layout.contains("android:id=\"@+id/ava\""));
		assertTrue(layout.contains("android:id=\"@+id/badge\""));
		assertTrue(layout.contains("android:visibility=\"gone\""));
		assertTrue(layout.contains("android:id=\"@+id/btn_accept\""));
		assertTrue(layout.contains("android:id=\"@+id/btn_reject\""));
		assertTrue(layout.contains("android:id=\"@+id/name\""));
		assertTrue(layout.contains("android:id=\"@+id/username\""));
		assertFalse(layout.contains("btn_allow"));
		assertFalse(layout.contains("btn_mute"));
		assertFalse("Button content descriptions must be set programmatically",
				layout.contains("android:contentDescription="));
	}

	private static void assertHasDeclaredField(Class<?> cls, String fieldName){
		for(Field field : cls.getDeclaredFields()){
			if(field.getName().equals(fieldName))
				return;
		}
		throw new AssertionError(cls.getSimpleName()+" should declare field "+fieldName);
	}

	private static void assertNoDeclaredField(Class<?> cls, String fieldName){
		for(Field field : cls.getDeclaredFields()){
			assertFalse(cls.getSimpleName()+" should not declare field "+fieldName,
					field.getName().equals(fieldName));
		}
	}

	private static void assertNoDeclaredMethod(Class<?> cls, String methodName){
		for(Method method : cls.getDeclaredMethods()){
			assertFalse(cls.getSimpleName()+" should not declare method "+methodName,
					method.getName().equals(methodName));
		}
	}

	private static Path resolveRes(String moduleRelative){
		Path direct=Paths.get(moduleRelative);
		return Files.exists(direct) ? direct : Paths.get("mastodon", moduleRelative);
	}

	private static String readRes(String moduleRelative) throws Exception{
		return new String(Files.readAllBytes(resolveRes(moduleRelative)), StandardCharsets.UTF_8);
	}
}
