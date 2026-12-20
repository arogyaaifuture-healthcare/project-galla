package app.galla.insights;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class AnswerCheckTest {
  static final String ROWS = "[{\"what\":\"Sales total\",\"value\":\"1250.00\"},{\"what\":\"Bills\",\"value\":\"12\"},{\"amount\":\"1,250.50\"}] kal ki sale";
  @Test void figuresThatCameFromTheRowsPass() {
    assertTrue(AnswerCheck.supported("Sale thi ₹1250.00 aur 12 bills.", ROWS));
    assertTrue(AnswerCheck.supported("Total ₹1,250 from 12 bills", ROWS), "grouping commas and trailing zeros do not matter");
    assertTrue(AnswerCheck.supported("Rs. 1250.5 collected", ROWS));
    assertTrue(AnswerCheck.supported("No money figures here, just 3 words", ROWS), "only rupee figures are checked");
  }
  @Test void aFigureThatIsNotInTheRowsFails() {
    assertFalse(AnswerCheck.supported("Sales were ₹1300.00", ROWS));
    assertFalse(AnswerCheck.supported("₹1250.00 and also ₹99", ROWS));
    assertFalse(AnswerCheck.supported("INR 12.5 lakh", ROWS));
  }
}
