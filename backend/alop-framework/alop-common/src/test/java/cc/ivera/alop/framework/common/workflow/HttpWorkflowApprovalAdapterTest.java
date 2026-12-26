package cc.ivera.alop.framework.common.workflow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class HttpWorkflowApprovalAdapterTest {

  @Test
  void callsInternalWorkflowEndpointsAndFailsClosedWithoutToken() throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
    server.createContext("/internal/workflow/v1/instances", exchange -> {
      String token = exchange.getRequestHeaders().getFirst(HttpWorkflowApprovalAdapter.INTERNAL_TOKEN_HEADER);
      if (!"wf-tok".equals(token)) {
        byte[] err = "{\"code\":\"INTERNAL_ACCESS_DENIED\"}".getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(403, err.length);
        try (OutputStream os = exchange.getResponseBody()) { os.write(err); }
        return;
      }
      String respJson = "POST".equals(exchange.getRequestMethod())
          ? "{\"code\":\"0\",\"data\":{\"instance\":{\"id\":77,\"instanceId\":\"wf-100-77\",\"processKey\":\"agreement-approval\",\"status\":\"RUNNING\"},\"initialTask\":{\"id\":88}}}"
          : "{\"code\":\"0\",\"data\":{\"id\":77,\"instanceId\":\"wf-100-77\",\"processKey\":\"agreement-approval\",\"status\":\"APPROVED\"}}";
      byte[] bytes = respJson.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, bytes.length);
      try (OutputStream os = exchange.getResponseBody()) { os.write(bytes); }
    });
    server.start();
    try {
      String url = "http://127.0.0.1:" + server.getAddress().getPort();

      // Missing token -> fail-closed 503
      HttpWorkflowApprovalAdapter noTok = new HttpWorkflowApprovalAdapter(url, "");
      BusinessException unconf = assertThrows(BusinessException.class,
          () -> noTok.findApproval(100L, "AGREEMENT", 501L));
      assertEquals(503, unconf.error().httpStatus());

      // Valid token -> start & find
      HttpWorkflowApprovalAdapter client = new HttpWorkflowApprovalAdapter(url, "wf-tok");
      var started = client.startApproval(new WorkflowApprovalPort.StartApprovalRequest(
          100L, 1001L, "agreement-approval", 1, "AGREEMENT", 501L, "HIGH", null, null));
      assertEquals("wf-100-77", started.instanceId());
      assertEquals(88L, started.initialTaskId());
      assertEquals("RUNNING", started.status());

      var found = client.findApproval(100L, "AGREEMENT", 501L).orElseThrow();
      assertTrue(found.isApproved());
      assertEquals("agreement-approval", found.processKey());
    } finally {
      server.stop(0);
    }
  }
}
