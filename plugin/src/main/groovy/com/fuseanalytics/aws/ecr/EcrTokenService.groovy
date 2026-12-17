package com.fuseanalytics.aws.ecr

import software.amazon.awssdk.services.ecr.EcrClient
import software.amazon.awssdk.services.ecr.model.*

import groovy.json.*
import java.time.Instant
import java.time.OffsetDateTime

public class EcrTokenService {

    private final File awsDir;

    public EcrTokenService() {
        awsDir = new File("${System.getProperty("user.home")}/.aws/")
        awsDir.mkdirs()
    }

    private List<AuthorizationData> cacheTokens(File tokenFile, List<AuthorizationData> tokens) {
        tokenFile.withWriter { Writer writer ->
            writer.write(JsonOutput.toJson(tokens.collect { AuthorizationData token ->
                [
                        authorizationToken: token.authorizationToken(),
                        expiresAt         : token.expiresAt()?.toString(),
                        proxyEndpoint     : token.proxyEndpoint()
                ]
            }))
        }
        return tokens
    }

    private EcrToken decodeToken( AuthorizationData data ) {
        String token = data.authorizationToken()
        String[] tokenArr = new String( token.decodeBase64(), "UTF-8").split(":")
        return new EcrToken( tokenArr[0], tokenArr[1] )
    }

    EcrToken getEcrToken() {
        File cachedToken = new File(awsDir, "cache-token.json")
        if( cachedToken.exists() ) {
            def json = new JsonSlurper().parseText( cachedToken.text )
            List<AuthorizationData> tokens = json.collect { Map tokenJson ->
                Instant expiration = parseExpiration( tokenJson.expiresAt as String)
                AuthorizationData.builder()
                        .authorizationToken(tokenJson.authorizationToken as String)
                        .expiresAt(expiration)
                        .proxyEndpoint(tokenJson.proxyEndpoint as String)
                        .build()
            }
            AuthorizationData token = tokens.find { AuthorizationData t ->
                if (Instant.now().isBefore(t.expiresAt())) return true
                return false
            }
            if (token) return decodeToken(token)
        }
        EcrClient ecr = EcrClient.builder().build()
        GetAuthorizationTokenResponse res = ecr.getAuthorizationToken(GetAuthorizationTokenRequest.builder().build())
        List<EcrToken> tokens = cacheTokens(cachedToken, res.authorizationData())
                .collect { AuthorizationData data -> decodeToken(data) }
        return tokens.first()
    }

    Instant parseExpiration(String timestamp) {
        if( timestamp.endsWith("Z") ) {
            return Instant.parse(timestamp)
        } else {
            return OffsetDateTime.parse(timestamp, "yyyy-MM-dd'T'HH:mm:ssxxxx").toInstant()
        }
    }
}