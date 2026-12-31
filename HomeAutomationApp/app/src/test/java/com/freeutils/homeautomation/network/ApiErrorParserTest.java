package com.freeutils.homeautomation.network;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;

import org.junit.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import javax.net.ssl.SSLHandshakeException;

import okhttp3.MediaType;
import okhttp3.ResponseBody;
import retrofit2.Response;

public class ApiErrorParserTest {

    private final Gson gson = new Gson();

    @Test
    public void messageFromError_readsApiMessage() {
        Response<Object> response = Response.error(401,
                ResponseBody.create("{\"success\":false,\"message\":\"Invalid credentials\",\"data\":null}",
                        MediaType.get("application/json")));

        String message = ApiErrorParser.messageFromError(response, gson,
                "Login failed. Please check your credentials.",
                "Unauthorized. Please login again.",
                "Access denied.",
                "Requested resource was not found.");

        assertEquals("Invalid credentials", message);
    }

    @Test
    public void messageFromError_handlesEmptyBody() {
        Response<Object> response = Response.error(400,
                ResponseBody.create("", MediaType.get("application/json")));

        String message = ApiErrorParser.messageFromError(response, gson,
                "Login failed. Please try again.",
                "Unauthorized. Please login again.",
                "Access denied.",
                "Requested resource was not found.");

        assertEquals("Login failed. Please try again.", message);
    }

    @Test
    public void messageFromError_handlesHtmlBody() {
        Response<Object> response = Response.error(502,
                ResponseBody.create("<html><body>Bad Gateway</body></html>",
                        MediaType.get("text/html")));

        String message = ApiErrorParser.messageFromError(response, gson,
                "Login failed. Please try again.",
                "Unauthorized. Please login again.",
                "Access denied.",
                "Requested resource was not found.");

        assertEquals("Server error. Please try again later.", message);
    }

    @Test
    public void messageFromError_handlesMalformedJson() {
        Response<Object> response = Response.error(500,
                ResponseBody.create("{not-json", MediaType.get("application/json")));

        String message = ApiErrorParser.messageFromError(response, gson,
                "Login failed. Please try again.",
                "Unauthorized. Please login again.",
                "Access denied.",
                "Requested resource was not found.");

        assertEquals("Server error. Please try again later.", message);
    }

    @Test
    public void messageFromError_handlesUnexpectedJsonShape() {
        Response<Object> response = Response.error(403,
                ResponseBody.create("[\"oops\"]", MediaType.get("application/json")));

        String message = ApiErrorParser.messageFromError(response, gson,
                "Fallback",
                "Unauthorized. Please login again.",
                "Access denied.",
                "Requested resource was not found.");

        assertEquals("Access denied.", message);
    }

    @Test
    public void messageFromError_handlesNullErrorBody() {
        Response<Object> response = Response.error(404, ResponseBody.create(new byte[0], null));

        String message = ApiErrorParser.messageFromError(response, gson,
                "Fallback",
                "Unauthorized. Please login again.",
                "Access denied.",
                "Requested resource was not found.");

        assertEquals("Requested resource was not found.", message);
    }

    @Test
    public void parseErrorBody_returnsNullForNonJson() {
        Response<Object> response = Response.error(401,
                ResponseBody.create("Unauthorized", MediaType.get("text/plain")));

        ApiResponse<?> parsed = ApiErrorParser.parseErrorBody(response, gson);
        assertNull(parsed);
    }

    @Test
    public void parseErrorBody_parsesValidErrorEnvelope() {
        Response<Object> response = Response.error(409,
                ResponseBody.create("{\"success\":false,\"message\":\"Already exists\",\"data\":null}",
                        MediaType.get("application/json")));

        ApiResponse<?> parsed = ApiErrorParser.parseErrorBody(response, gson);
        assertNotNull(parsed);
        assertEquals("Already exists", parsed.getMessage());
        assertEquals(false, parsed.isSuccess());
    }

    @Test
    public void messageFromError_rateLimited() {
        Response<Object> response = Response.error(429,
                ResponseBody.create("{}", MediaType.get("application/json")));

        String message = ApiErrorParser.messageFromError(response, gson, "Fallback", null, null, null);
        assertEquals("Too many requests. Please wait and try again.", message);
    }

    @Test
    public void networkMessage_mapsCommonFailures() {
        assertTrue(ApiErrorParser.networkMessage(new SocketTimeoutException("timeout")).contains("timed out"));
        assertTrue(ApiErrorParser.networkMessage(new UnknownHostException("dns")).contains("Cannot reach server"));
        assertTrue(ApiErrorParser.networkMessage(new SSLHandshakeException("bad cert")).contains("Secure connection"));
        assertTrue(ApiErrorParser.networkMessage(new IOException("socket closed")).contains("Network error"));
        assertTrue(ApiErrorParser.networkMessage(new RuntimeException("boom")).contains("Unexpected error"));
    }
}
