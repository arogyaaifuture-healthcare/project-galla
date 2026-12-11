package app.galla;

import static org.junit.jupiter.api.Assertions.*;

import app.galla.whatsapp.PhoneNumbers;
import org.junit.jupiter.api.Test;

class PhoneNumbersTest {
  @Test void tenDigitIndianMobileGetsCountryCode() { assertEquals("+919876543210", PhoneNumbers.normalize("98765 43210", "IN").e164()); }
  @Test void acceptsZeroPrefixPlusAnd91Forms() {
    for (var s : new String[] { "09876543210", "919876543210", "+91 98765-43210", "0091 (98765) 43210" }) assertEquals("+919876543210", PhoneNumbers.normalize(s, "IN").e164(), s);
  }
  @Test void bareNumberOutsideIndiaNeedsPlus() {
    assertFalse(PhoneNumbers.normalize("98765 43210", "US").valid());
    assertEquals("+14155552671", PhoneNumbers.normalize("+1 415 555 2671", "US").e164());
  }
  @Test void rejectsBadInput() {
    for (var s : new String[] { null, "", "  ", "abc", "12345", "+91 12345 67890", "+91 98765", "+0123456789", "98765 4321x", "+9198765432109999" }) assertFalse(PhoneNumbers.normalize(s, "IN").valid(), String.valueOf(s));
  }
  @Test void landlineIsValidButFlagged() {
    var l = PhoneNumbers.normalize("+91 22 2345 6789", "IN");
    assertTrue(l.valid()); assertTrue(l.landline());
    assertFalse(PhoneNumbers.normalize("9876543210", "IN").landline());
  }
  @Test void maskHidesMiddleDigits() {
    assertEquals("+91 ••••• ••210", PhoneNumbers.mask("+919876543210"));
    assertEquals("", PhoneNumbers.mask(null));
  }
}
