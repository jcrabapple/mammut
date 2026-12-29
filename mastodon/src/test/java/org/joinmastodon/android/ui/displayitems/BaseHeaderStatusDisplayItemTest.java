package org.joinmastodon.android.ui.displayitems;

import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Status;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Instant;

import me.grishka.appkit.imageloader.ImageLoaderViewHolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BaseHeaderStatusDisplayItemTest{

	@Test
	public void baseClassIsPackagePrivateAbstractExtendingStatusDisplayItem(){
		int mods=BaseHeaderStatusDisplayItem.class.getModifiers();
		assertTrue(Modifier.isAbstract(mods));
		assertFalse(Modifier.isPublic(mods));
		assertFalse(Modifier.isProtected(mods));
		assertFalse(Modifier.isPrivate(mods));
		assertEquals(StatusDisplayItem.class, BaseHeaderStatusDisplayItem.class.getSuperclass());
	}

	@Test
	public void headerSubclassesExtendBaseAndPreserveInstanceofRelationships(){
		assertEquals(BaseHeaderStatusDisplayItem.class, HeaderStatusDisplayItem.class.getSuperclass());
		assertEquals(BaseHeaderStatusDisplayItem.class, CompactHeaderStatusDisplayItem.class.getSuperclass());
		assertEquals(HeaderStatusDisplayItem.class, CheckableHeaderStatusDisplayItem.class.getSuperclass());

		assertFalse(HeaderStatusDisplayItem.class.isAssignableFrom(CompactHeaderStatusDisplayItem.class));
		assertFalse(CompactHeaderStatusDisplayItem.class.isAssignableFrom(HeaderStatusDisplayItem.class));
	}

	@Test
	public void holderHierarchyPreservesBaseAndInstanceofRelationships(){
		int baseHolderMods=BaseHeaderStatusDisplayItem.Holder.class.getModifiers();
		assertTrue(Modifier.isAbstract(baseHolderMods));
		assertTrue(Modifier.isStatic(baseHolderMods));
		assertEquals(StatusDisplayItem.Holder.class, BaseHeaderStatusDisplayItem.Holder.class.getSuperclass());
		assertTrue(ImageLoaderViewHolder.class.isAssignableFrom(BaseHeaderStatusDisplayItem.Holder.class));

		assertEquals(BaseHeaderStatusDisplayItem.Holder.class, HeaderStatusDisplayItem.Holder.class.getSuperclass());
		assertEquals(BaseHeaderStatusDisplayItem.Holder.class, CompactHeaderStatusDisplayItem.Holder.class.getSuperclass());
		assertEquals(HeaderStatusDisplayItem.Holder.class, CheckableHeaderStatusDisplayItem.Holder.class.getSuperclass());

		assertFalse(HeaderStatusDisplayItem.Holder.class.isAssignableFrom(CompactHeaderStatusDisplayItem.Holder.class));
		assertFalse(CompactHeaderStatusDisplayItem.Holder.class.isAssignableFrom(HeaderStatusDisplayItem.Holder.class));
	}

	@Test
	public void statusFieldContractLivesOnBaseClass() throws Exception{
		Field baseStatus=BaseHeaderStatusDisplayItem.class.getDeclaredField("status");
		assertEquals(Status.class, baseStatus.getType());
		assertTrue(Modifier.isPublic(baseStatus.getModifiers()));
		assertTrue(Modifier.isFinal(baseStatus.getModifiers()));

		assertEquals(baseStatus, HeaderStatusDisplayItem.class.getField("status"));
		assertEquals(baseStatus, CompactHeaderStatusDisplayItem.class.getField("status"));
	}

	@Test
	public void subclassesDoNotRedeclareSharedFieldsOrImageMethods(){
		String[] sharedFields={"user", "createdAt", "avaRequest", "accountID", "emojiHelper", "parsedName", "status"};
		for(String fieldName : sharedFields){
			assertNoDeclaredField(HeaderStatusDisplayItem.class, fieldName);
			assertNoDeclaredField(CompactHeaderStatusDisplayItem.class, fieldName);
		}
		assertNoDeclaredMethod(HeaderStatusDisplayItem.class, "getImageCount");
		assertNoDeclaredMethod(HeaderStatusDisplayItem.class, "getImageRequest");
		assertNoDeclaredMethod(CompactHeaderStatusDisplayItem.class, "getImageCount");
		assertNoDeclaredMethod(CompactHeaderStatusDisplayItem.class, "getImageRequest");
	}

	@Test
	public void resolveAvatarUrlRespectsPlayGifsPreference(){
		Account account=new Account();
		account.avatar="https://example.social/avatar.gif";
		account.avatarStatic="https://example.social/avatar_static.png";

		assertEquals("https://example.social/avatar.gif", BaseHeaderStatusDisplayItem.resolveAvatarUrl(account, true));
		assertEquals("https://example.social/avatar_static.png", BaseHeaderStatusDisplayItem.resolveAvatarUrl(account, false));
	}

	@Test
	public void resolveDisplayTimestampHandlesNullStatusAndEditedAt(){
		Instant createdAt=Instant.parse("2026-01-01T10:00:00Z");
		Instant editedAt=Instant.parse("2026-01-01T12:30:00Z");

		assertFalse(BaseHeaderStatusDisplayItem.isEditedTimestamp(null));
		assertEquals(createdAt, BaseHeaderStatusDisplayItem.resolveDisplayTimestamp(null, createdAt));

		Status unedited=new Status();
		unedited.editedAt=null;
		assertFalse(BaseHeaderStatusDisplayItem.isEditedTimestamp(unedited));
		assertEquals(createdAt, BaseHeaderStatusDisplayItem.resolveDisplayTimestamp(unedited, createdAt));

		Status edited=new Status();
		edited.editedAt=editedAt;
		assertTrue(BaseHeaderStatusDisplayItem.isEditedTimestamp(edited));
		assertEquals(editedAt, BaseHeaderStatusDisplayItem.resolveDisplayTimestamp(edited, createdAt));
	}

	private static void assertNoDeclaredField(Class<?> cls, String fieldName){
		for(Field field : cls.getDeclaredFields()){
			assertFalse(cls.getSimpleName()+" should not redeclare field "+fieldName,
					field.getName().equals(fieldName));
		}
	}

	private static void assertNoDeclaredMethod(Class<?> cls, String methodName){
		for(Method method : cls.getDeclaredMethods()){
			if(method.isSynthetic() || method.isBridge())
				continue;
			assertFalse(cls.getSimpleName()+" should not redeclare method "+methodName,
					method.getName().equals(methodName));
		}
	}
}
