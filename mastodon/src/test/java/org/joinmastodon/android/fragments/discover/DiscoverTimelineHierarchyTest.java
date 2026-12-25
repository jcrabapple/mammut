package org.joinmastodon.android.fragments.discover;

import org.joinmastodon.android.fragments.StatusListFragment;
import org.joinmastodon.android.utils.ProvidesAssistContent;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class DiscoverTimelineHierarchyTest{

	@Test
	public void baseClassesAreAbstractWithExpectedSuperclasses(){
		assertTrue(Modifier.isAbstract(BaseDiscoverTimelineFragment.class.getModifiers()));
		assertEquals(StatusListFragment.class, BaseDiscoverTimelineFragment.class.getSuperclass());

		assertTrue(Modifier.isAbstract(BasePublicTimelineFragment.class.getModifiers()));
		assertEquals(BaseDiscoverTimelineFragment.class, BasePublicTimelineFragment.class.getSuperclass());
		assertTrue(ProvidesAssistContent.ProvidesWebUri.class.isAssignableFrom(BasePublicTimelineFragment.class));
	}

	@Test
	public void publicTimelinesExtendBasePublicTimelineFragment(){
		assertEquals(BasePublicTimelineFragment.class, LocalTimelineFragment.class.getSuperclass());
		assertEquals(BasePublicTimelineFragment.class, FederatedTimelineFragment.class.getSuperclass());
	}

	@Test
	public void bubbleAndDiscoverPostsExtendBaseDiscoverDirectly(){
		assertEquals(BaseDiscoverTimelineFragment.class, BubbleTimelineFragment.class.getSuperclass());
		assertEquals(BaseDiscoverTimelineFragment.class, DiscoverPostsFragment.class.getSuperclass());
		assertFalse(BasePublicTimelineFragment.class.isAssignableFrom(BubbleTimelineFragment.class));
		assertFalse(BasePublicTimelineFragment.class.isAssignableFrom(DiscoverPostsFragment.class));
	}

	@Test
	public void concreteFragmentsPreservePublicZeroArgConstructors() throws Exception{
		Class<?>[] fragments={
				LocalTimelineFragment.class,
				FederatedTimelineFragment.class,
				BubbleTimelineFragment.class,
				DiscoverPostsFragment.class
		};
		for(Class<?> cls : fragments){
			assertFalse(cls.getSimpleName()+" must be concrete", Modifier.isAbstract(cls.getModifiers()));
			assertTrue(cls.getSimpleName()+" must be public", Modifier.isPublic(cls.getModifiers()));
			Constructor<?> ctor=cls.getConstructor();
			assertNotNull(ctor);
			assertTrue(Modifier.isPublic(ctor.getModifiers()));
		}
	}

	@Test
	public void publicTimelinesDoNotDeclareDeadMaxIdOrBannerFields(){
		assertNoDeclaredField(LocalTimelineFragment.class, "maxID");
		assertNoDeclaredField(LocalTimelineFragment.class, "bannerHelper");
		assertNoDeclaredField(FederatedTimelineFragment.class, "maxID");
		assertNoDeclaredField(FederatedTimelineFragment.class, "bannerHelper");
		assertNoDeclaredField(BubbleTimelineFragment.class, "bannerHelper");
		assertNoDeclaredField(DiscoverPostsFragment.class, "bannerHelper");
	}

	@Test
	public void discoverPostsPreservesOffsetPaginationField() throws Exception{
		Field realOffset=DiscoverPostsFragment.class.getDeclaredField("realOffset");
		assertEquals(int.class, realOffset.getType());
	}

	private static void assertNoDeclaredField(Class<?> cls, String fieldName){
		for(Field field : cls.getDeclaredFields()){
			assertFalse(cls.getSimpleName()+" should not declare field "+fieldName,
					field.getName().equals(fieldName));
		}
	}
}
