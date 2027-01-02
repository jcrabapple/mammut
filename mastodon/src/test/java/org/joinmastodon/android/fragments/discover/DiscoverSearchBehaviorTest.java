package org.joinmastodon.android.fragments.discover;

import org.junit.Test;

import java.lang.reflect.Field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class DiscoverSearchBehaviorTest{

	@Test
	public void searchFragmentDoesNotDeclareUnusedProgressVisibilityListener(){
		for(Class<?> inner : SearchFragment.class.getDeclaredClasses()){
			if("ProgressVisibilityListener".equals(inner.getSimpleName())){
				throw new AssertionError("Unused ProgressVisibilityListener interface should be removed");
			}
		}
	}

	@Test
	public void discoverFragmentDeclaresProgrammaticTabSyncGuard() throws Exception{
		Field guard=DiscoverFragment.class.getDeclaredField("syncingSearchTabBar");
		assertEquals(boolean.class, guard.getType());
	}

	@Test
	public void resolveScrollableTargetFragmentHandlesNullSafely(){
		assertNull(DiscoverFragment.resolveScrollableTargetFragment(true, null, null));
		assertNull(DiscoverFragment.resolveScrollableTargetFragment(false, null, null));
	}

	@Test
	public void resolveScrollableTargetFragmentMethodSignatureMatchesContract() throws Exception{
		var method=DiscoverFragment.class.getDeclaredMethod(
				"resolveScrollableTargetFragment",
				boolean.class,
				android.app.Fragment.class,
				android.app.Fragment.class
		);
		assertTrue(java.lang.reflect.Modifier.isStatic(method.getModifiers()));
		assertEquals(android.app.Fragment.class, method.getReturnType());
	}
}
