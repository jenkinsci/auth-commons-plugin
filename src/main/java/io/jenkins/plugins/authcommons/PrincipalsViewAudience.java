package io.jenkins.plugins.authcommons;

import edu.umd.cs.findbugs.annotations.CheckForNull;
import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import hudson.Util;
import hudson.model.Descriptor;
import hudson.model.View;
import hudson.security.SecurityRealm;
import hudson.util.FormValidation;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import jenkins.model.IdStrategy;
import jenkins.model.Jenkins;
import jenkins.model.dashboard.ViewAudience;
import jenkins.model.dashboard.ViewAudienceDescriptor;
import net.sf.json.JSONArray;
import net.sf.json.JSONObject;
import org.jenkinsci.Symbol;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;
import org.kohsuke.stapler.AncestorInPath;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.HttpResponse;
import org.kohsuke.stapler.QueryParameter;
import org.kohsuke.stapler.StaplerRequest2;
import org.kohsuke.stapler.verb.GET;
import org.kohsuke.stapler.verb.POST;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

/**
 * Pins a view to the dashboard by default for some users and the members of some groups.
 */
@Restricted(NoExternalUse.class)
public class PrincipalsViewAudience extends ViewAudience {

    /** The form field, which holds one {@code USER:sid} or {@code GROUP:sid} per line. */
    private static final String FIELD = "principals";

    private final List<Entry> entries;

    /**
     * @param entries the users and groups; with none, the view is not pinned for anyone
     * @throws IllegalArgumentException if the list is {@code null}, or an entry is neither a user nor a group
     */
    @DataBoundConstructor
    public PrincipalsViewAudience(List<Entry> entries) {
        if (entries == null) {
            throw new IllegalArgumentException("List the users and groups as entries");
        }
        for (Entry entry : entries) {
            if (entry == null || entry.type == null) {
                throw new IllegalArgumentException("Each entry needs either a user or a group");
            }
        }
        this.entries = new ArrayList<>(entries);
    }

    @NonNull
    public List<Entry> getEntries() {
        return Collections.unmodifiableList(entries);
    }

    /**
     * The users and groups for the form, one per line.
     */
    @NonNull
    public String getPrincipals() {
        return entries.stream().map(Entry::toString).collect(Collectors.joining("\n"));
    }

    /**
     * The users and groups to show as chosen, with their names from the directory if it knows them.
     */
    @NonNull
    public String getPrincipalsJson() {
        JSONArray array = new JSONArray();
        for (Entry entry : entries) {
            Principal known = PrincipalSearch.lookup(entry.sid, entry.type);
            // Keeps the stored SID, as the directory can return it in another form
            array.add((known == null
                            ? new Principal(entry.sid, entry.type, entry.sid, null)
                            : new Principal(
                                    entry.sid, entry.type, known.displayName(), known.description(), known.avatarUrl()))
                    .toJson());
        }
        return array.toString();
    }

    @Override
    public boolean includes(@NonNull Authentication authentication) {
        SecurityRealm realm = Jenkins.get().getSecurityRealm();
        IdStrategy userIdStrategy = realm.getUserIdStrategy();
        IdStrategy groupIdStrategy = realm.getGroupIdStrategy();
        Set<String> groups = null;
        for (Entry entry : entries) {
            if (entry.type == PrincipalType.USER) {
                if (userIdStrategy.equals(entry.sid, authentication.getName())) {
                    return true;
                }
            } else {
                if (groups == null) {
                    groups = new HashSet<>();
                    for (GrantedAuthority authority : authentication.getAuthorities()) {
                        String group = authority.getAuthority();
                        if (group != null) {
                            groups.add(groupIdStrategy.keyFor(group));
                        }
                    }
                }
                if (groups.contains(groupIdStrategy.keyFor(entry.sid))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * A user or a group. Exactly one of {@link #setUser} and {@link #setGroup} is called.
     */
    public static final class Entry {

        private PrincipalType type;
        private String sid;

        @DataBoundConstructor
        public Entry() {}

        private Entry(@NonNull PrincipalType type, @NonNull String sid) {
            set(type, sid);
        }

        @NonNull
        public static Entry user(@NonNull String sid) {
            return new Entry(PrincipalType.USER, sid);
        }

        @NonNull
        public static Entry group(@NonNull String sid) {
            return new Entry(PrincipalType.GROUP, sid);
        }

        @CheckForNull
        public String getUser() {
            return type == PrincipalType.USER ? sid : null;
        }

        /**
         * @throws IllegalArgumentException if the user is empty, or the entry already has a user or group
         */
        @DataBoundSetter
        public void setUser(String user) {
            set(PrincipalType.USER, user);
        }

        @CheckForNull
        public String getGroup() {
            return type == PrincipalType.GROUP ? sid : null;
        }

        /**
         * @throws IllegalArgumentException if the group is empty, or the entry already has a user or group
         */
        @DataBoundSetter
        public void setGroup(String group) {
            set(PrincipalType.GROUP, group);
        }

        private void set(PrincipalType type, String sid) {
            if (this.type != null) {
                throw new IllegalArgumentException(
                        "An entry is either a user or a group, not both: " + this + " and " + type + ":" + sid);
            }
            String trimmed = Util.fixEmptyAndTrim(sid);
            if (trimmed == null) {
                throw new IllegalArgumentException(
                        "The " + type.name().toLowerCase(Locale.ROOT) + " of an entry is empty");
            }
            this.type = type;
            this.sid = trimmed;
        }

        /**
         * Reads a line of the form, {@code USER:sid} or {@code GROUP:sid}.
         *
         * @return the entry, or {@code null} if the line is not one
         */
        @CheckForNull
        static Entry parse(@NonNull String line) {
            String trimmed = line.trim();
            for (PrincipalType type : PrincipalType.values()) {
                String prefix = type.name() + ':';
                if (trimmed.startsWith(prefix)
                        && !trimmed.substring(prefix.length()).isBlank()) {
                    return new Entry(type, trimmed.substring(prefix.length()));
                }
            }
            return null;
        }

        /**
         * As a line of the form.
         */
        @Override
        public String toString() {
            return type + ":" + sid;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Entry other && type == other.type && Objects.equals(sid, other.sid);
        }

        @Override
        public int hashCode() {
            return Objects.hash(type, sid);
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
         * Reads the form field of {@code principalsField}, which has one {@code USER:sid} or {@code GROUP:sid} per
         * line.
         */
        @Override
        public PrincipalsViewAudience newInstance(StaplerRequest2 req, @NonNull JSONObject formData)
                throws FormException {
            List<Entry> entries = new ArrayList<>();
            for (String line : formData.optString(FIELD).lines().toList()) {
                if (line.isBlank()) {
                    continue;
                }
                Entry entry = Entry.parse(line);
                if (entry == null) {
                    throw new Descriptor.FormException(
                            Messages.PrincipalsViewAudience_InvalidPrincipal(line.trim()), FIELD);
                }
                entries.add(entry);
            }
            return new PrincipalsViewAudience(entries);
        }

        /**
         * Searches for users and groups, for those who can choose who the view is pinned for.
         */
        @GET
        public HttpResponse doSearchPrincipals(
                @AncestorInPath View view,
                @QueryParameter String q,
                @QueryParameter String type,
                @QueryParameter Integer limit) {
            checkCanChoose(view);
            return PrincipalSearch.searchResponse(q, type, limit);
        }

        /**
         * Checks that each line is a user or a group, and warns when there are none, which is allowed, as
         * Configuration as Code can set it.
         */
        @POST
        public FormValidation doCheckPrincipals(@AncestorInPath View view, @QueryParameter String value) {
            checkCanChoose(view);
            List<String> lines =
                    Util.fixNull(value).lines().filter(line -> !line.isBlank()).toList();
            if (lines.isEmpty()) {
                return FormValidation.warning(Messages.PrincipalsViewAudience_NobodyChosen());
            }
            return lines.stream()
                    .filter(line -> Entry.parse(line) == null)
                    .findFirst()
                    .map(line -> FormValidation.error(Messages.PrincipalsViewAudience_InvalidPrincipal(line.trim())))
                    .orElseGet(FormValidation::ok);
        }
    }
}
