package org.dataanaliticsent.Calidad.Presentacion;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Pattern;
import org.dataanaliticsent.TroncoComun.autorizacion.AccesoDenegadoException;
import org.dataanaliticsent.TroncoComun.autorizacion.AutorizacionApi;
import org.dataanaliticsent.TroncoComun.autorizacion.SolicitudAcceso;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadActualApi;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Autoriza antes de que MVC deserialice JSON o procese el CSV multipart. */
public class QualityAccessFilter extends OncePerRequestFilter {
    private static final int MAX_JSON_BYTES = 262144;
    private static final Pattern PATH = Pattern.compile("^/api/v1/projects/([^/]+)/(quality-assets|csv-inputs(?:/preview)?|quality-rules(?:/[^/]+(?:/versions)?)?|quality-evaluations(?:/[^/]+(?:/results)?)?|quality-incidents(?:/[^/]+/(?:events|evidence))?|assets/[^/]+/(?:input|quality-overview))$", Pattern.CASE_INSENSITIVE);
    private final AutorizacionApi access;
    private final IdentidadActualApi identity;
    private final ProblemasHttp problems;
    public QualityAccessFilter(AutorizacionApi access, IdentidadActualApi identity, ProblemasHttp problems) {
        this.access = access; this.identity = identity; this.problems = problems;
    }
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        var matcher = PATH.matcher(request.getServletPath());
        var principal = SecurityContextHolder.getContext().getAuthentication();
        if (matcher.matches() && principal != null && principal.isAuthenticated() && !(principal instanceof AnonymousAuthenticationToken)) {
            String route = matcher.group(2), method = request.getMethod();
            String permission;
            if (route.startsWith("csv-inputs")) permission = "m2.inputs.upload";
            else if (route.endsWith("/evidence")) permission = "m2.evidence.read";
            else if (route.startsWith("quality-incidents")) permission = "m2.incidents.manage";
            else if (route.startsWith("quality-rules") && !"GET".equals(method)) permission = "m2.rules.manage";
            else if (route.startsWith("quality-evaluations") && "DELETE".equals(method)) permission = "m2.evaluations.delete";
            else if (route.equals("quality-evaluations") && "POST".equals(method)) permission = "m2.evaluations.execute";
            else permission = "m2.results.read";
            try { access.exigir(identity.usuarioId(), SolicitudAcceso.proyecto(permission, UUID.fromString(matcher.group(1)))); }
            catch (AccesoDenegadoException denied) { problems.escribir(request, response, 403, "ACCESS_DENIED", "La operación no está autorizada en este proyecto."); return; }
            catch (IllegalArgumentException invalid) { problems.escribir(request, response, 400, "INVALID_REQUEST", "Proyecto no válido."); return; }
        }
        if (matcher.matches() && !"GET".equals(request.getMethod())
                && (request.getContentType() == null || !request.getContentType().toLowerCase(java.util.Locale.ROOT).startsWith("multipart/"))) {
            if (request.getContentLengthLong() > MAX_JSON_BYTES) {
                problems.escribir(request, response, 413, "QUALITY_BODY_LIMIT", "Los parámetros de Calidad admiten hasta 256 KB."); return;
            }
            chain.doFilter(limited(request), response);
        } else chain.doFilter(request, response);
    }

    private HttpServletRequest limited(HttpServletRequest request) {
        return new HttpServletRequestWrapper(request) {
            private ServletInputStream input;
            @Override public ServletInputStream getInputStream() throws IOException {
                if (input == null) {
                    ServletInputStream source = super.getInputStream();
                    input = new ServletInputStream() {
                        private long consumed;
                        private void count(int amount) throws BodyLimitException {
                            if (amount > 0 && (consumed += amount) > MAX_JSON_BYTES) throw new BodyLimitException();
                        }
                        @Override public int read() throws IOException { int value = source.read(); if (value >= 0) count(1); return value; }
                        @Override public int read(byte[] bytes, int offset, int length) throws IOException {
                            if (consumed > MAX_JSON_BYTES) throw new BodyLimitException();
                            int amount = source.read(bytes, offset, (int) Math.min(length, MAX_JSON_BYTES + 1L - consumed));
                            count(amount); return amount;
                        }
                        @Override public boolean isFinished() { return source.isFinished(); }
                        @Override public boolean isReady() { return source.isReady(); }
                        @Override public void setReadListener(ReadListener listener) { source.setReadListener(listener); }
                        @Override public void close() throws IOException { source.close(); }
                    };
                }
                return input;
            }
            @Override public BufferedReader getReader() throws IOException { return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8)); }
        };
    }
    public static final class BodyLimitException extends IOException { }
}
