package com.springarchitect.service;

import com.springarchitect.model.DiagramRequest;
import com.springarchitect.model.RelationshipDto;
import com.springarchitect.model.UmlClassDto;
import com.squareup.javapoet.*;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Service;
import javax.lang.model.element.Modifier;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;

import com.springarchitect.model.AttributeDto;

import java.util.stream.Collectors;

/**
 * Service in charge of the core code generation logic.
 * It uses Java Poet to programmatically build the Java classes.
 */
@Service
public class CodeGenerationService {

    private static final String BASE_PACKAGE = "com.example.demo"; // Ajusta al paquete de la plantilla

    public void generateCode(DiagramRequest request) throws IOException {
        File projectDir = new File("generated-project");
        if (projectDir.exists()) deleteDirectory(projectDir); // limpia si existe
        projectDir.mkdir();

        // 1. Copiar la plantilla base
        copyTemplateProject(new File("spring-template"), projectDir);

        // 2. Directorio base para el código Java
        File outputDir = new File(projectDir, "src/main/java");
        if (!outputDir.exists()) outputDir.mkdirs();

        // 3. Generar el código dinámico (entities, repos, etc.)
        Map<String, UmlClassDto> classMap = request.getClasses().stream()
                .collect(Collectors.toMap(UmlClassDto::getId, umlClass -> umlClass));

        for (UmlClassDto umlClass : request.getClasses()) {
            // Entity
            TypeSpec entity = buildEntity(umlClass, classMap, request.getRelationships());
            JavaFile.builder(BASE_PACKAGE + ".entity", entity).build().writeTo(outputDir);

            // Repository
            TypeSpec repository = buildRepository(umlClass);
            JavaFile.builder(BASE_PACKAGE + ".repository", repository).build().writeTo(outputDir);

            // Service
            TypeSpec serviceInterface = buildServiceInterface(umlClass);
            JavaFile.builder(BASE_PACKAGE + ".service", serviceInterface).build().writeTo(outputDir);

            // Service Impl
            TypeSpec serviceImpl = buildServiceImplementation(umlClass);
            JavaFile.builder(BASE_PACKAGE + ".service.impl", serviceImpl).build().writeTo(outputDir);

            // Controller
            TypeSpec controller = buildController(umlClass);
            JavaFile.builder(BASE_PACKAGE + ".controller", controller).build().writeTo(outputDir);

            // DTO
            TypeSpec dto = buildDto(umlClass);
            JavaFile.builder(BASE_PACKAGE + ".dto", dto).build().writeTo(outputDir);
        }
    }

    private void copyTemplateProject(File sourceDir, File targetDir) throws IOException {
        Files.walk(sourceDir.toPath()).forEach(source -> {
            Path destination = targetDir.toPath().resolve(sourceDir.toPath().relativize(source));
            try {
                if (Files.isDirectory(source)) {
                    Files.createDirectories(destination);
                } else {
                    Files.copy(source, destination, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                throw new RuntimeException("Error copiando plantilla: " + source, e);
            }
        });
    }

    private void deleteDirectory(File directory) throws IOException {
        if (directory.isDirectory()) {
            for (File file : directory.listFiles()) {
                deleteDirectory(file);
            }
        }
        directory.delete();
    }

    private TypeSpec buildEntity(UmlClassDto umlClass,
                                 Map<String, UmlClassDto> classMap,
                                 List<RelationshipDto> relationships) {

        TypeSpec.Builder entityBuilder = TypeSpec.classBuilder(umlClass.getName())
                .addModifiers(Modifier.PUBLIC)
                .addAnnotation(Entity.class)
                .addAnnotation(Data.class)
                .addAnnotation(NoArgsConstructor.class)
                .addAnnotation(AllArgsConstructor.class);

        // --- Atributos ---
        for (AttributeDto attr : umlClass.getAttributes()) {
            TypeName typeName = mapToJavaType(attr.getType());

            FieldSpec.Builder fieldBuilder = FieldSpec.builder(typeName, toCamelCase(attr.getName()), Modifier.PRIVATE);

            // Si es el campo "id", agrega las anotaciones de persistencia
            if ("id".equalsIgnoreCase(attr.getName())) {
                fieldBuilder
                        .addAnnotation(ClassName.get("jakarta.persistence", "Id"))
                        .addAnnotation(
                                AnnotationSpec.builder(ClassName.get("jakarta.persistence", "GeneratedValue"))
                                        .addMember("strategy", "$T.IDENTITY", ClassName.get("jakarta.persistence", "GenerationType"))
                                        .build()
                        );
            }

            entityBuilder.addField(fieldBuilder.build());
        }


        // --- Relaciones ---
        for (RelationshipDto rel : relationships) {
            UmlClassDto source = classMap.get(rel.getSourceId());
            UmlClassDto target = classMap.get(rel.getTargetId());

            // si esta clase es la fuente
            if (umlClass.getId().equals(source.getId())) {
                switch (rel.getType()) {
                    case "many_to_one":
                        entityBuilder.addField(
                                FieldSpec.builder(ClassName.get(BASE_PACKAGE + ".entity", target.getName()),
                                                target.getName().toLowerCase(), Modifier.PRIVATE)
                                        .addAnnotation(ManyToOne.class)
                                        .addAnnotation(AnnotationSpec.builder(JoinColumn.class)
                                                .addMember("name", "$S", target.getName().toLowerCase() + "_id")
                                                .build())
                                        .build()
                        );
                        break;

                    case "one_to_one":
                        entityBuilder.addField(
                                FieldSpec.builder(ClassName.get(BASE_PACKAGE + ".entity", target.getName()),
                                                target.getName().toLowerCase(), Modifier.PRIVATE)
                                        .addAnnotation(OneToOne.class)
                                        .addAnnotation(AnnotationSpec.builder(JoinColumn.class)
                                                .addMember("name", "$S", target.getName().toLowerCase() + "_id")
                                                .build())
                                        .build()
                        );
                        break;

                    case "one_to_many":
                        entityBuilder.addField(
                                FieldSpec.builder(ParameterizedTypeName.get(ClassName.get(List.class),
                                                        ClassName.get(BASE_PACKAGE + ".entity", target.getName())),
                                                target.getName().toLowerCase() + "s", Modifier.PRIVATE)
                                        .initializer("new $T<>()", ArrayList.class)
                                        .addAnnotation(AnnotationSpec.builder(OneToMany.class)
                                                .addMember("mappedBy", "$S", source.getName().toLowerCase())
                                                .build())
                                        .build()
                        );
                        break;

                    case "many_to_many":
                        entityBuilder.addField(
                                FieldSpec.builder(ParameterizedTypeName.get(ClassName.get(Set.class),
                                                        ClassName.get(BASE_PACKAGE + ".entity", target.getName())),
                                                target.getName().toLowerCase() + "s", Modifier.PRIVATE)
                                        .initializer("new $T<>()", HashSet.class)
                                        .addAnnotation(ManyToMany.class)
                                        .addAnnotation(AnnotationSpec.builder(JoinTable.class)
                                                .addMember("name", "$S", umlClass.getName().toLowerCase() + "_" + target.getName().toLowerCase())
                                                .addMember("joinColumns", "@$T(name = $S)", JoinColumn.class, umlClass.getName().toLowerCase() + "_id")
                                                .addMember("inverseJoinColumns", "@$T(name = $S)", JoinColumn.class, target.getName().toLowerCase() + "_id")
                                                .build())
                                        .build()
                        );
                        break;
                }
            }

            // si esta clase es el target
            if (umlClass.getId().equals(target.getId())) {
                switch (rel.getType()) {
                    case "one_to_one":
                        entityBuilder.addField(
                                FieldSpec.builder(ClassName.get(BASE_PACKAGE + ".entity", source.getName()),
                                                source.getName().toLowerCase(), Modifier.PRIVATE)
                                        .addAnnotation(AnnotationSpec.builder(OneToOne.class)
                                                .addMember("mappedBy", "$S", target.getName().toLowerCase())
                                                .build())
                                        .build()
                        );
                        break;

                    case "one_to_many":
                        entityBuilder.addField(
                                FieldSpec.builder(ClassName.get(BASE_PACKAGE + ".entity", source.getName()),
                                                source.getName().toLowerCase(), Modifier.PRIVATE)
                                        .addAnnotation(ManyToOne.class)
                                        .addAnnotation(AnnotationSpec.builder(JoinColumn.class)
                                                .addMember("name", "$S", source.getName().toLowerCase() + "_id")
                                                .build())
                                        .build()
                        );
                        break;

                    case "many_to_many":
                        entityBuilder.addField(
                                FieldSpec.builder(ParameterizedTypeName.get(ClassName.get(Set.class),
                                                        ClassName.get(BASE_PACKAGE + ".entity", source.getName())),
                                                source.getName().toLowerCase() + "s", Modifier.PRIVATE)
                                        .initializer("new $T<>()", HashSet.class)
                                        .addAnnotation(AnnotationSpec.builder(ManyToMany.class)
                                                .addMember("mappedBy", "$S", target.getName().toLowerCase() + "s")
                                                .build())
                                        .build()
                        );
                        break;
                }
            }
        }

        return entityBuilder.build();
    }


    private TypeSpec buildRepository(UmlClassDto umlClass) {
        ClassName jpaRepository = ClassName.get("org.springframework.data.jpa.repository", "JpaRepository");
        ClassName entityClass = ClassName.get(BASE_PACKAGE + ".entity", umlClass.getName());
        ParameterizedTypeName repositoryType = ParameterizedTypeName.get(jpaRepository, entityClass, ClassName.get(Long.class));

        return TypeSpec.interfaceBuilder(umlClass.getName() + "Repository")
                .addAnnotation(ClassName.get("org.springframework.stereotype", "Repository"))
                .addModifiers(Modifier.PUBLIC)
                .addSuperinterface(repositoryType)
                .build();
    }

    private TypeSpec buildServiceInterface(UmlClassDto umlClass) {
        ClassName dtoClass = ClassName.get(BASE_PACKAGE + ".dto", umlClass.getName() + "Dto");
        ClassName listClass = ClassName.get(List.class);
        ParameterizedTypeName listDto = ParameterizedTypeName.get(listClass, dtoClass);
        String varName = toCamelCase(umlClass.getName());

        return TypeSpec.interfaceBuilder(umlClass.getName() + "Service")
                .addModifiers(Modifier.PUBLIC)
                .addMethod(MethodSpec.methodBuilder("create" + umlClass.getName())
                        .addModifiers(Modifier.PUBLIC, Modifier.ABSTRACT)
                        .addParameter(dtoClass, varName + "Dto")
                        .returns(dtoClass)
                        .build())
                .addMethod(MethodSpec.methodBuilder("get" + umlClass.getName() + "ById")
                        .addModifiers(Modifier.PUBLIC, Modifier.ABSTRACT)
                        .addParameter(ClassName.get(Long.class), "id")
                        .returns(dtoClass)
                        .build())
                .addMethod(MethodSpec.methodBuilder("getAll" + umlClass.getName() + "s")
                        .addModifiers(Modifier.PUBLIC, Modifier.ABSTRACT)
                        .returns(listDto)
                        .build())
                .addMethod(MethodSpec.methodBuilder("update" + umlClass.getName())
                        .addModifiers(Modifier.PUBLIC, Modifier.ABSTRACT)
                        .addParameter(ClassName.get(Long.class), "id")
                        .addParameter(dtoClass, varName + "Dto")
                        .returns(dtoClass)
                        .build())
                .addMethod(MethodSpec.methodBuilder("delete" + umlClass.getName())
                        .addModifiers(Modifier.PUBLIC, Modifier.ABSTRACT)
                        .addParameter(ClassName.get(Long.class), "id")
                        .returns(TypeName.VOID)
                        .build())
                .build();
    }

    private TypeSpec buildServiceImplementation(UmlClassDto umlClass) {

        //Construcción de tipos de clases mediante ClassName
        ClassName serviceInterface = ClassName.get(BASE_PACKAGE + ".service", umlClass.getName() + "Service");
        ClassName repository = ClassName.get(BASE_PACKAGE + ".repository", umlClass.getName() + "Repository");
        ClassName entity = ClassName.get(BASE_PACKAGE + ".entity", umlClass.getName());
        ClassName dto = ClassName.get(BASE_PACKAGE + ".dto", umlClass.getName() + "Dto");

        //Construcción del nombre de la variable
        String varName = toCamelCase(umlClass.getName());
        String repoName = varName + "Repository";

        // Creación del campo del repositorio
        FieldSpec repoField = FieldSpec.builder(repository, repoName, Modifier.PRIVATE, Modifier.FINAL).build();

        //  Métodos del servicio
        MethodSpec create = MethodSpec.methodBuilder("create" + umlClass.getName())
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .addParameter(dto, varName + "Dto")
                .returns(dto)
                .addStatement("$T entity = new $T()", entity, entity)
                .addStatement("$T.copyProperties($LDto, entity)", ClassName.get("org.springframework.beans", "BeanUtils"), varName)
                .addStatement("entity = $L.save(entity)", repoName)
                .addStatement("$T response = new $T()", dto, dto)
                .addStatement("$T.copyProperties(entity, response)", ClassName.get("org.springframework.beans", "BeanUtils"))
                .addStatement("return response")
                .build();

        MethodSpec getById = MethodSpec.methodBuilder("get" + umlClass.getName() + "ById")
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .addParameter(Long.class, "id")
                .returns(dto)
                .addStatement("$T entity = $L.findById(id).orElseThrow(() -> new RuntimeException($S))", entity, repoName, umlClass.getName() + " not found")
                .addStatement("$T response = new $T()", dto, dto)
                .addStatement("$T.copyProperties(entity, response)", ClassName.get("org.springframework.beans", "BeanUtils"))
                .addStatement("return response")
                .build();

        MethodSpec getAll = MethodSpec.methodBuilder("getAll" + umlClass.getName() + "s")
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .returns(ParameterizedTypeName.get(ClassName.get(List.class), dto))
                .addStatement("return $L.findAll().stream().map(entity -> {\n" +
                                "    $T response = new $T();\n" +
                                "    $T.copyProperties(entity, response);\n" +
                                "    return response;\n" +
                                "}).collect($T.toList())", repoName, dto, dto,
                        ClassName.get("org.springframework.beans", "BeanUtils"),
                        ClassName.get("java.util.stream", "Collectors"))
                .build();

        MethodSpec update = MethodSpec.methodBuilder("update" + umlClass.getName())
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .addParameter(Long.class, "id")
                .addParameter(dto, varName + "Dto")
                .returns(dto)
                .addStatement("$T entity = $L.findById(id).orElseThrow(() -> new RuntimeException($S))", entity, repoName, umlClass.getName() + " not found")
                .addStatement("$T.copyProperties($LDto, entity)", ClassName.get("org.springframework.beans", "BeanUtils"), varName)
                .addStatement("entity = $L.save(entity)", repoName)
                .addStatement("$T response = new $T()", dto, dto)
                .addStatement("$T.copyProperties(entity, response)", ClassName.get("org.springframework.beans", "BeanUtils"))
                .addStatement("return response")
                .build();

        MethodSpec delete = MethodSpec.methodBuilder("delete" + umlClass.getName())
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .addParameter(Long.class, "id")
                .returns(TypeName.VOID)
                .addStatement("if (!$L.existsById(id)) throw new RuntimeException($S)", repoName, umlClass.getName() + " not found")
                .addStatement("$L.deleteById(id)", repoName)
                .build();

        // 3. Construcción de la clase Impl
        return TypeSpec.classBuilder(umlClass.getName() + "ServiceImpl")
                .addModifiers(Modifier.PUBLIC)
                .addSuperinterface(serviceInterface)
                .addAnnotation(ClassName.get("org.springframework.stereotype", "Service"))
                .addAnnotation(ClassName.get("lombok", "RequiredArgsConstructor"))
                .addField(repoField)
                .addMethod(create)
                .addMethod(getById)
                .addMethod(getAll)
                .addMethod(update)
                .addMethod(delete)
                .build();
    }

    private TypeSpec buildController(UmlClassDto umlClass) {
        ClassName service = ClassName.get(BASE_PACKAGE + ".service", umlClass.getName() + "Service");
        ClassName dto = ClassName.get(BASE_PACKAGE + ".dto", umlClass.getName() + "Dto");

        String varName = toCamelCase(umlClass.getName());
        String serviceVar = varName + "Service";

        FieldSpec serviceField = FieldSpec.builder(service, serviceVar, Modifier.PRIVATE, Modifier.FINAL).build();

        // ---- CREATE ----
        MethodSpec create = MethodSpec.methodBuilder("create" + umlClass.getName())
                .addAnnotation(AnnotationSpec.builder(ClassName.get("org.springframework.web.bind.annotation", "PostMapping")).build())
                .addModifiers(Modifier.PUBLIC)
                .returns(ParameterizedTypeName.get(
                        ClassName.get("org.springframework.http", "ResponseEntity"),
                        dto
                ))
                .addParameter(ParameterSpec.builder(dto, varName + "Dto")
                        .addAnnotation(ClassName.get("org.springframework.web.bind.annotation", "RequestBody"))
                        .build())
                .addStatement("return $T.ok($L.create$L($LDto))",
                        ClassName.get("org.springframework.http", "ResponseEntity"),
                        serviceVar, umlClass.getName(), varName)
                .build();

        // ---- GET BY ID ----
        MethodSpec getById = MethodSpec.methodBuilder("get" + umlClass.getName() + "ById")
                .addAnnotation(AnnotationSpec.builder(ClassName.get("org.springframework.web.bind.annotation", "GetMapping"))
                        .addMember("value", "$S", "/{id}")
                        .build())
                .addModifiers(Modifier.PUBLIC)
                .returns(ParameterizedTypeName.get(
                        ClassName.get("org.springframework.http", "ResponseEntity"),
                        dto
                ))
                .addParameter(ParameterSpec.builder(Long.class, "id")
                        .addAnnotation(ClassName.get("org.springframework.web.bind.annotation", "PathVariable"))
                        .build())
                .addStatement("return $T.ok($L.get$LById(id))",
                        ClassName.get("org.springframework.http", "ResponseEntity"),
                        serviceVar, umlClass.getName())
                .build();

        // ---- GET ALL ----
        MethodSpec getAll = MethodSpec.methodBuilder("getAll" + umlClass.getName() + "s")
                .addAnnotation(AnnotationSpec.builder(ClassName.get("org.springframework.web.bind.annotation", "GetMapping")).build())
                .addModifiers(Modifier.PUBLIC)
                .returns(ParameterizedTypeName.get(
                        ClassName.get("org.springframework.http", "ResponseEntity"),
                        ParameterizedTypeName.get(ClassName.get(List.class), dto)
                ))
                .addStatement("return $T.ok($L.getAll$Ls())",
                        ClassName.get("org.springframework.http", "ResponseEntity"),
                        serviceVar, umlClass.getName())
                .build();

        // ---- UPDATE ----
        MethodSpec update = MethodSpec.methodBuilder("update" + umlClass.getName())
                .addAnnotation(AnnotationSpec.builder(ClassName.get("org.springframework.web.bind.annotation", "PutMapping"))
                        .addMember("value", "$S", "/{id}")
                        .build())
                .addModifiers(Modifier.PUBLIC)
                .returns(ParameterizedTypeName.get(
                        ClassName.get("org.springframework.http", "ResponseEntity"),
                        dto
                ))
                .addParameter(ParameterSpec.builder(Long.class, "id")
                        .addAnnotation(ClassName.get("org.springframework.web.bind.annotation", "PathVariable"))
                        .build())
                .addParameter(ParameterSpec.builder(dto, varName + "Dto")
                        .addAnnotation(ClassName.get("org.springframework.web.bind.annotation", "RequestBody"))
                        .build())
                .addStatement("return $T.ok($L.update$L(id, $LDto))",
                        ClassName.get("org.springframework.http", "ResponseEntity"),
                        serviceVar, umlClass.getName(), varName)
                .build();

        // ---- DELETE ----
        MethodSpec delete = MethodSpec.methodBuilder("delete" + umlClass.getName())
                .addAnnotation(AnnotationSpec.builder(ClassName.get("org.springframework.web.bind.annotation", "DeleteMapping"))
                        .addMember("value", "$S", "/{id}")
                        .build())
                .addModifiers(Modifier.PUBLIC)
                .returns(ParameterizedTypeName.get(
                        ClassName.get("org.springframework.http", "ResponseEntity"),
                        WildcardTypeName.subtypeOf(Object.class)
                ))
                .addParameter(ParameterSpec.builder(Long.class, "id")
                        .addAnnotation(ClassName.get("org.springframework.web.bind.annotation", "PathVariable"))
                        .build())
                .addStatement("$L.delete$L(id)", serviceVar, umlClass.getName())
                .addStatement("return $T.noContent().build()", ClassName.get("org.springframework.http", "ResponseEntity"))
                .build();

        return TypeSpec.classBuilder(umlClass.getName() + "Controller")
                .addModifiers(Modifier.PUBLIC)
                .addAnnotation(ClassName.get("org.springframework.web.bind.annotation", "RestController"))
                .addAnnotation(AnnotationSpec.builder(ClassName.get("org.springframework.web.bind.annotation", "RequestMapping"))
                        .addMember("value", "$S", "/api/" + umlClass.getName().toLowerCase() + "s")
                        .build())
                .addAnnotation(ClassName.get("lombok", "RequiredArgsConstructor"))
                .addField(serviceField)
                .addMethod(create)
                .addMethod(getById)
                .addMethod(getAll)
                .addMethod(update)
                .addMethod(delete)
                .build();
    }


    private TypeSpec buildDto(UmlClassDto umlClass) {
        TypeSpec.Builder dtoBuilder = TypeSpec.classBuilder(umlClass.getName() + "Dto")
                .addAnnotation(ClassName.get("lombok", "Data"))
                .addAnnotation(ClassName.get("lombok", "NoArgsConstructor"))
                .addAnnotation(ClassName.get("lombok", "AllArgsConstructor"))
                .addModifiers(Modifier.PUBLIC);

        for (AttributeDto attr : umlClass.getAttributes()) {
            TypeName attrType = mapToJavaType(attr.getType());
            dtoBuilder.addField(
                    FieldSpec.builder(attrType, toCamelCase(attr.getName()))
                            .addModifiers(Modifier.PRIVATE)
                            .build()
            );
        }
        return dtoBuilder.build();
    }

    private String toCamelCase(String name) {
        return name.substring(0, 1).toLowerCase() + name.substring(1);
    }

    private TypeName mapToJavaType(String type) {
        switch (type.toLowerCase()) {
            case "string":
                return ClassName.get(String.class);
            case "long":
                return TypeName.LONG.box();
            case "integer":
                return TypeName.INT.box();
            case "double":
                return TypeName.DOUBLE.box();
            case "float":
                return TypeName.FLOAT.box();
            case "boolean":
                return TypeName.BOOLEAN.box();
            case "date":
                return ClassName.get("java.util", "Date");
            case "localdatetime":
                return ClassName.get("java.time", "LocalDateTime");
            case "localdate":
                return ClassName.get("java.time", "LocalDate");
            case "bigdecimal":
                return ClassName.get("java.math", "BigDecimal");
            case "list":
                return ParameterizedTypeName.get(ClassName.get(List.class), TypeName.OBJECT);
            default:
                return ClassName.bestGuess(type);
        }
    }

}
