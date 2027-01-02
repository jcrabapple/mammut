package org.joinmastodon.android.fragments;

import org.joinmastodon.android.fragments.ListMemberSearchOverlayController.OverlayState;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ListMemberSearchOverlayControllerTest{

	@Test
	public void openAttachesOnceAndRegistersBackCallback(){
		OverlayState state=new OverlayState();
		AtomicInteger attaches=new AtomicInteger();
		AtomicInteger backRegistrations=new AtomicInteger();

		assertTrue(state.open(attaches::incrementAndGet, backRegistrations::incrementAndGet));
		assertTrue(state.isOpen());
		assertFalse(state.isDismissing());
		assertTrue(state.isBackCallbackRegistered());
		assertEquals(1, attaches.get());
		assertEquals(1, backRegistrations.get());
	}

	@Test
	public void repeatedOpenCallsAreBlockedWhileOverlayIsOpen(){
		OverlayState state=new OverlayState();
		AtomicInteger attaches=new AtomicInteger();
		AtomicInteger backRegistrations=new AtomicInteger();

		assertTrue(state.open(attaches::incrementAndGet, backRegistrations::incrementAndGet));
		assertFalse(state.open(attaches::incrementAndGet, backRegistrations::incrementAndGet));
		assertFalse(state.open(attaches::incrementAndGet, backRegistrations::incrementAndGet));

		assertEquals(1, attaches.get());
		assertEquals(1, backRegistrations.get());
	}

	@Test
	public void openIsBlockedWhileDismissAnimationIsInProgress(){
		OverlayState state=new OverlayState();
		AtomicInteger attaches=new AtomicInteger();
		AtomicInteger backRegistrations=new AtomicInteger();
		AtomicInteger backRemovals=new AtomicInteger();
		AtomicInteger dismissAnimations=new AtomicInteger();

		assertTrue(state.open(attaches::incrementAndGet, backRegistrations::incrementAndGet));
		assertTrue(state.dismiss(backRemovals::incrementAndGet, dismissAnimations::incrementAndGet));
		assertTrue(state.isDismissing());
		assertFalse(state.isBackCallbackRegistered());

		assertFalse(state.open(attaches::incrementAndGet, backRegistrations::incrementAndGet));
		assertEquals(1, attaches.get());
		assertEquals(1, backRegistrations.get());
	}

	@Test
	public void dismissWhenClosedIsNoOp(){
		OverlayState state=new OverlayState();
		AtomicInteger backRemovals=new AtomicInteger();
		AtomicInteger dismissAnimations=new AtomicInteger();

		assertFalse(state.dismiss(backRemovals::incrementAndGet, dismissAnimations::incrementAndGet));
		assertFalse(state.isOpen());
		assertFalse(state.isDismissing());
		assertEquals(0, backRemovals.get());
		assertEquals(0, dismissAnimations.get());
	}

	@Test
	public void repeatedDismissCallsAreIdempotent(){
		OverlayState state=new OverlayState();
		AtomicInteger backRemovals=new AtomicInteger();
		AtomicInteger dismissAnimations=new AtomicInteger();

		assertTrue(state.open(()->{}, ()->{}));
		assertTrue(state.dismiss(backRemovals::incrementAndGet, dismissAnimations::incrementAndGet));
		assertFalse(state.dismiss(backRemovals::incrementAndGet, dismissAnimations::incrementAndGet));
		assertFalse(state.dismiss(backRemovals::incrementAndGet, dismissAnimations::incrementAndGet));

		assertEquals(1, backRemovals.get());
		assertEquals(1, dismissAnimations.get());
	}

	@Test
	public void finishDismissCleansUpOnceAndAllowsReopening(){
		OverlayState state=new OverlayState();
		AtomicInteger attaches=new AtomicInteger();
		AtomicInteger backRegistrations=new AtomicInteger();
		AtomicInteger backRemovals=new AtomicInteger();
		AtomicInteger dismissAnimations=new AtomicInteger();
		AtomicInteger cleanups=new AtomicInteger();

		assertTrue(state.open(attaches::incrementAndGet, backRegistrations::incrementAndGet));
		assertTrue(state.dismiss(backRemovals::incrementAndGet, dismissAnimations::incrementAndGet));

		state.finishDismiss(cleanups::incrementAndGet);
		state.finishDismiss(cleanups::incrementAndGet);
		assertEquals(1, cleanups.get());
		assertFalse(state.isOpen());
		assertFalse(state.isDismissing());

		assertFalse(state.dismiss(backRemovals::incrementAndGet, dismissAnimations::incrementAndGet));
		assertTrue(state.open(attaches::incrementAndGet, backRegistrations::incrementAndGet));
		assertEquals(2, attaches.get());
		assertEquals(2, backRegistrations.get());
	}
}
