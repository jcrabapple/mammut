package org.joinmastodon.android.ui.sheets;

import org.joinmastodon.android.ui.sheets.AccountSwitcherSheet.DismissalMode;
import org.joinmastodon.android.ui.sheets.AccountSwitcherSheet.RowClickAction;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class AccountSwitcherSheetDismissalTest{

	@Test
	public void pickerClickUsesAnimatedDismissalAndCustomCallback(){
		RowClickAction activeAction=AccountSwitcherSheet.decideRowClickAction(true, true, true, true);
		assertEquals(RowClickAction.PICKER_CALLBACK, activeAction);
		assertEquals(DismissalMode.ANIMATED, activeAction.dismissalMode);

		RowClickAction inactiveAction=AccountSwitcherSheet.decideRowClickAction(true, false, false, false);
		assertEquals(RowClickAction.PICKER_CALLBACK, inactiveAction);
		assertEquals(DismissalMode.ANIMATED, inactiveAction.dismissalMode);
	}

	@Test
	public void activeAccountWithHomeFragmentDismissesAndOpensSelfProfile(){
		RowClickAction action=AccountSwitcherSheet.decideRowClickAction(false, true, true, true);
		assertEquals(RowClickAction.OPEN_SELF_PROFILE, action);
		assertEquals(DismissalMode.ANIMATED, action.dismissalMode);
	}

	@Test
	public void activeAccountWithoutHomeFragmentStillDismisses(){
		RowClickAction action=AccountSwitcherSheet.decideRowClickAction(false, true, false, true);
		assertEquals(RowClickAction.DISMISS_ONLY, action);
		assertEquals(DismissalMode.ANIMATED, action.dismissalMode);
	}

	@Test
	public void switchingToExistingAccountDismissesWithoutAnimation(){
		RowClickAction withHome=AccountSwitcherSheet.decideRowClickAction(false, false, true, true);
		assertEquals(RowClickAction.SWITCH_ACCOUNT, withHome);
		assertEquals(DismissalMode.WITHOUT_ANIMATION, withHome.dismissalMode);

		RowClickAction withoutHome=AccountSwitcherSheet.decideRowClickAction(false, false, false, true);
		assertEquals(RowClickAction.SWITCH_ACCOUNT, withoutHome);
		assertEquals(DismissalMode.WITHOUT_ANIMATION, withoutHome.dismissalMode);
	}

	@Test
	public void missingAccountStillDismissesSheet(){
		RowClickAction action=AccountSwitcherSheet.decideRowClickAction(false, false, true, false);
		assertEquals(RowClickAction.DISMISS_ONLY, action);
		assertEquals(DismissalMode.ANIMATED, action.dismissalMode);
	}
}
