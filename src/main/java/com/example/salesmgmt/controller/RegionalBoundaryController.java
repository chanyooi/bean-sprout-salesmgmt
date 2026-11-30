package com.example.salesmgmt.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Set;

@RestController
public class RegionalBoundaryController {
    // V-World legal EMD boundaries (2023-07-29), simplified/reprojected by kr-admin-geojson.
    // Immutable revision. Never send vendor addresses or sales to the upstream source.
    static final String SOURCE = "https://raw.githubusercontent.com/KnellBalm/kr-admin-geojson/3a859f2a45be8acf8237d9eefd9565f99cc603da/emd.geojson";
    private static final Set<String> CITIES = Set.of("구미시","김천시","칠곡군");
    private final ObjectMapper mapper;
    private final HttpClient client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NORMAL).build();
    private volatile ObjectNode cached;
    private volatile long lastFailure;
    public RegionalBoundaryController(ObjectMapper mapper){this.mapper=mapper;}

    @GetMapping("/region-sales/boundaries")
    public ResponseEntity<?> boundaries(){
        ObjectNode result=cached;
        if(result==null)result=load();
        if(result==null)return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(java.util.Map.of("message","행정구역 경계 자료를 불러오지 못했습니다."));
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePrivate()).body(result);
    }

    private synchronized ObjectNode load(){
        if(cached!=null)return cached;
        if(System.currentTimeMillis()-lastFailure<15000)return null;
        String[] urls={SOURCE,"https://cdn.jsdelivr.net/gh/KnellBalm/kr-admin-geojson@3a859f2a45be8acf8237d9eefd9565f99cc603da/emd.geojson"};
        for(String url:urls){
            try{
                var request=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15)).GET().build();
                var response=client.send(request,HttpResponse.BodyHandlers.ofInputStream());
                try(var stream=response.body()){
                    if(response.statusCode()!=200)continue;
                    var bytes=stream.readNBytes(16_000_001);
                    if(bytes.length>16_000_000)continue;
                    ObjectNode candidate=filter(mapper.readTree(bytes));
                    if(candidate.path("features").size()>0){cached=candidate;return cached;}
                }
            }catch(InterruptedException ex){Thread.currentThread().interrupt();break;}
            catch(Exception ex){/* try the immutable mirror, then return a recoverable error */}
        }
        lastFailure=System.currentTimeMillis();return null;
    }

    ObjectNode filter(JsonNode root){
        ObjectNode output=mapper.createObjectNode();
        output.put("type","FeatureCollection");
        var features=output.putArray("features");
        for(JsonNode feature:root.path("features")){
            JsonNode p=feature.path("properties"),geometry=feature.path("geometry");
            String city=p.path("SGG_NM").asText(), name=p.path("EMD_KOR_NM").asText();
            if(!CITIES.contains(city)||name.isBlank())continue;
            String kind=geometry.path("type").asText();
            if(!kind.equals("Polygon")&&!kind.equals("MultiPolygon"))continue;
            ObjectNode out=features.addObject();out.put("type","Feature");
            ObjectNode props=out.putObject("properties");
            props.put("city",city);props.put("name",name);
            props.put("admin",p.path("HJD_NM").asText());props.put("key",city+" "+name);
            out.set("geometry",geometry);
        }
        return output;
    }
}
