package com.freeutils.homeautomation.tcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.buffer.ByteBufUtil;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.MessageToMessageEncoder;

import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class TcpMessageEncoder extends MessageToMessageEncoder<Object> {
    private final ObjectMapper objectMapper;

    public TcpMessageEncoder(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void encode(ChannelHandlerContext ctx, Object msg, List<Object> out) throws Exception {
        String json;
        if (msg instanceof String s) {
            json = s;
        } else {
            json = objectMapper.writeValueAsString(msg);
        }
        if (!json.endsWith("\n")) {
            json = json + "\n";
        }
        out.add(ByteBufUtil.encodeString(ctx.alloc(), CharBuffer.wrap(json), StandardCharsets.UTF_8));
    }
}
