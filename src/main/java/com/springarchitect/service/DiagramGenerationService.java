package com.springarchitect.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

@Service
public class DiagramGenerationService {

    private static final String API_URL = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-preview-05-20:generateContent?key=YOUR_API_KEY"; // REMOVE THIS LINE IF YOU HAVE ONE
    private static final ObjectMapper objectMapper = new ObjectMapper();

    public JsonNode generateDiagramFromJson(String transcript) throws IOException, InterruptedException {
        String prompt = "Generate a UML diagram JSON for a Spring Boot application based on the following description. The JSON must match the provided schema. The diagram should include classes and relationships. The classes must have properties, getters, setters, and constructors. The relationships must be one-to-many, many-to-many, or one-to-one. Description: " + transcript;

        String requestBody = String.format("""
            {
              "contents": [
                {
                  "parts": [
                    {
                      "text": "%s"
                    }
                  ]
                }
              ],
              "generationConfig": {
                "responseMimeType": "application/json",
                "responseSchema": {
                  "type": "object",
                  "properties": {
                    "classes": {
                      "type": "array",
                      "items": {
                        "type": "object",
                        "properties": {
                          "id": { "type": "string" },
                          "name": { "type": "string" },
                          "attributes": {
                            "type": "array",
                            "items": { "type": "string" }
                          }
                        },
                        "required": ["id", "name", "attributes"]
                      }
                    },
                    "relationships": {
                      "type": "array",
                      "items": {
                        "type": "object",
                        "properties": {
                          "id": { "type": "string" },
                          "sourceId": { "type": "string" },
                          "targetId": { "type": "string" },
                          "type": { "type": "string", "enum": ["association", "many_to_many", "one_to_many", "inheritance", "composition"] }
                        },
                        "required": ["id", "sourceId", "targetId", "type"]
                      }
                    }
                  },
                  "required": ["classes", "relationships"]
                }
              }
            }
        """, prompt.replace("\"", "\\\"").replace("\n", "\\n"));

        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(API_URL))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() != 200) {
            throw new IOException("Failed to call Gemini API: " + response.body());
        }

        JsonNode rootNode = objectMapper.readTree(response.body());
        JsonNode generatedContent = rootNode.get("candidates").get(0).get("content").get("parts").get(0).get("text");

        return objectMapper.readTree(generatedContent.asText());
    }
}
