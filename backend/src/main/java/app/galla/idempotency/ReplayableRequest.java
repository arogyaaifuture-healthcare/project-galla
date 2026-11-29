package app.galla.idempotency;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Serves an already-read body again so the controller can still parse it. */
class ReplayableRequest extends HttpServletRequestWrapper {
  private final byte[] body;
  ReplayableRequest(HttpServletRequest r, byte[] body) { super(r); this.body = body; }
  @Override public ServletInputStream getInputStream() {
    var in = new ByteArrayInputStream(body);
    return new ServletInputStream() {
      @Override public boolean isFinished() { return in.available() == 0; }
      @Override public boolean isReady() { return true; }
      @Override public void setReadListener(ReadListener l) { throw new UnsupportedOperationException(); }
      @Override public int read() { return in.read(); }
    };
  }
  @Override public BufferedReader getReader() { return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8)); }
}
