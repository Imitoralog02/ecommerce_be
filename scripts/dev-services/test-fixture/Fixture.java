package com.neora.devfixture;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;

/** Isolated lifecycle fixture; never loads application modules, DB, Redis or Kafka. */
public final class Fixture {
    public static void start(String name,String[] args)throws Exception{
        if(!"2026-12-26T20:00:00.0000000Z".equals(System.getenv("FIXTURE_LITERAL")))throw new IllegalStateException("Environment literal was changed");
        int port=0;Path log=null;
        for(String argument:args){
            if(argument.startsWith("--server.port="))port=Integer.parseInt(argument.substring(14));
            if(argument.startsWith("--logging.file.name="))log=Path.of(argument.substring(20));
        }
        if(log==null)throw new IllegalArgumentException("Fixture log path missing");
        Files.createDirectories(log.getParent());
        String version=new String(Fixture.class.getResourceAsStream("/fixture-version.txt").readAllBytes(),StandardCharsets.UTF_8).trim();
        Path folder=log.getParent(),output=log;
        if(version.equals("bad")||Files.exists(folder.resolve("crash-loop.flag"))){System.err.println("fixture controlled startup failure");System.exit(17);}
        Files.writeString(log,"started "+name+" "+version+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",port),0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/actuator/health",exchange->{
            boolean degraded=Files.exists(folder.resolve("degraded.flag"));
            byte[] bytes=(degraded?"{\"status\":\"DOWN\"}":"{\"status\":\"UP\"}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","application/json");
            exchange.sendResponseHeaders(degraded?503:200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
        });
        server.createContext("/version",exchange->{byte[] bytes=version.getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();});
        server.createContext("/stderr",exchange->{System.err.println("fixture-after-rotation");exchange.sendResponseHeaders(204,-1);exchange.close();});
        Runtime.getRuntime().addShutdownHook(new Thread(()->{try{Files.writeString(output,"graceful shutdown\n",StandardOpenOption.APPEND);}catch(Exception ignored){}server.stop(0); }));
        server.start();
    }
}
