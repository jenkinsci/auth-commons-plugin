package io.jenkins.plugins.authcommons;

import edu.umd.cs.findbugs.annotations.CheckForNull;
import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import hudson.Util;
import hudson.model.View;
import hudson.security.SecurityRealm;
import hudson.util.FormValidation;
import java.util.List;
import java.util.Objects;
import jenkins.model.Jenkins;
import jenkins.model.dashboard.ViewAudience;
import jenkins.model.dashboard.ViewAudienceDescriptor;
import net.sf.json.JSONArray;
import org.jenkinsci.Symbol;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;
import org.kohsuke.stapler.AncestorInPath;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.HttpResponse;
import org.kohsuke.stapler.QueryParameter;
import org.kohsuke.stapler.verb.GET;
import org.kohsuke.stapler.verb.POST;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

/**
 * Pins a view to the dashboard by default for some users and the members of some groups.
 */
@Restricted(NoExternalUse.class)
public class PrincipalsViewAudience extends ViewAudience {

    private final String principals;

    /**
     * @param principals one per line, as {@code USER:sid} or {@code GROUP:sid}
     */
    @DataBoundConstructor
    public PrincipalsViewAudience(String principals) {
        this.principals = Util.fixNull(principals);
    }

    @NonNull
    public String getPrincipals() {
        return principals;
    }

    /**
     * The users and groups to show as chosen, with their names from the directory if it knows them.
     */
    @NonNull
    public String getPrincipalsJson() {
        JSONArray array = new JSONArray();
        for (Entry entry : Entry.parseAll(principals)) {
            Principal known = PrincipalSearch.lookup(entry.sid(), entry.type());
            // Keeps the stored SID, as the directory can return it in another form
            array.add((known == null
                            ? new Principal(entry.sid(), entry.type(), entry.sid(), null)
                            : new Principal(
                                    entry.sid(),
                                    entry.type(),
                                    known.displayName(),
                                    known.description(),
                                    known.avatarUrl()))
                    .toJson());
        }
        return array.toString();
    }

    @Override
    public boolean includes(@NonNull Authentication authentication) {
        SecurityRealm realm = Jenkins.get().getSecurityRealm();
        return Entry.parseAll(principals).stream().anyMatch(entry -> switch (entry.type()) {
            case USER -> realm.getUserIdStrategy().equals(entry.sid(), authentication.getName());
            case GROUP ->
                authentication.getAuthorities().stream()
                        .map(GrantedAuthority::getAuthority)
                        .filter(Objects::nonNull)
                        .anyMatch(group -> realm.getGroupIdStrategy().equals(entry.sid(), group));
        });
    }

    private record Entry(PrincipalType type, String sid) {

        static List<Entry> parseAll(String principals) {
            return principals.lines().map(Entry::parse).filter(Objects::nonNull).toList();
        }

        @CheckForNull
        static Entry parse(String line) {
            String trimmed = line.trim();
            for (PrincipalType type : PrincipalType.values()) {
                String prefix = type.name() + ':';
                if (trimmed.startsWith(prefix) && trimmed.length() > prefix.length()) {
                    return new Entry(type, trimmed.substring(prefix.length()));
                }
            }
            return null;
        }
    }

    @Extension
    @Symbol("principals")
    public static class DescriptorImpl extends ViewAudienceDescriptor {

        @NonNull
        @Override
        public String getDisplayName() {
            return Messages.PrincipalsViewAudience_DisplayName();
        }

        public boolean isPrincipalSearchAvailable() {
            return PrincipalSearch.isAvailable();
        }

        /**
         * Searches for users and groups, for those who can configure the view.
         */
        @GET
        public HttpResponse doSearchPrincipals(
                @AncestorInPath View view,
                @QueryParameter String q,
                @QueryParameter String type,
                @QueryParameter Integer limit) {
            checkCanConfigure(view);
            return PrincipalSearch.searchResponse(q, type, limit);
        }

        @POST
        public FormValidation doCheckPrincipals(@AncestorInPath View view, @QueryParameter String value) {
            checkCanConfigure(view);
            List<String> lines =
                    Util.fixNull(value).lines().filter(line -> !line.isBlank()).toList();
            if (lines.isEmpty()) {
                return FormValidation.error(Messages.PrincipalsViewAudience_NoPrincipals());
            }
            return lines.stream()
                    .filter(line -> Entry.parse(line) == null)
                    .findFirst()
                    .map(line -> FormValidation.error(Messages.PrincipalsViewAudience_InvalidPrincipal(line.trim())))
                    .orElseGet(FormValidation::ok);
        }

        private static void checkCanConfigure(@CheckForNull View view) {
            if (view == null) {
                Jenkins.get().checkPermission(Jenkins.ADMINISTER);
            } else {
                view.checkPermission(View.CONFIGURE);
            }
        }
    }
}
