package com.freeutils.homeautomation.tcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.MessageToMessageDecoder;

import java.util.List;

public class TcpMessageDecoder extends MessageToMessageDecoder<String> {
    private final ObjectMapper objectMapper;

    public TcpMessageDecoder(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void decode(ChannelHandlerContext ctx, String msg, List<Object> out) throws Exception {
        String trimmed = msg == null ? "" : msg.trim();
        if (trimmed.isEmpty()) {
            return;
        }
        TcpMessage message = objectMapper.readValue(trimmed, TcpMessage.class);
        out.add(message);
    }
}
