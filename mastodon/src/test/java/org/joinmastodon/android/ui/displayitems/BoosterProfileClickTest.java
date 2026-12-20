package org.joinmastodon.android.ui.displayitems;

import org.joinmastodon.android.model.Account;
import org.junit.Test;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class BoosterProfileClickTest{

	@Test
	public void boosterClickListenerCreatedWhenAccountPresent(){
		Account booster=new Account();
		booster.id="booster-1";
		booster.username="booster";
		booster.displayName="Booster";

		assertNotNull(StatusDisplayItem.buildAccountProfileClickListener("acc-1", booster, null));
	}

	@Test
	public void boosterClickListenerIsNullWhenAccountMissing(){
		assertNull(StatusDisplayItem.buildAccountProfileClickListener("acc-1", null, null));
	}

	@Test
	public void unwrapActivityReturnsNullForNullContext(){
		assertNull(StatusDisplayItem.unwrapActivity(null));
	}
}
