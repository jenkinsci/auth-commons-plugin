package io.jenkins.plugins.authcommons;

import static io.jenkins.plugins.authcommons.PrincipalsViewAudience.Entry.group;
import static io.jenkins.plugins.authcommons.PrincipalsViewAudience.Entry.user;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.model.Item;
import hudson.model.ListView;
import hudson.model.User;
import hudson.model.View;
import hudson.security.SecurityRealm;
import hudson.util.FormValidation;
import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.Set;
import jenkins.model.Jenkins;
import jenkins.model.dashboard.PinnedByDefaultViewProperty;
import jenkins.model.experimentalflags.UserExperimentalFlagsProperty;
import net.sf.json.JSONArray;
import org.htmlunit.FailingHttpStatusCodeException;
import org.htmlunit.HttpMethod;
import org.htmlunit.WebRequest;
import org.htmlunit.html.HtmlForm;
import org.htmlunit.html.HtmlSelect;
import org.htmlunit.html.HtmlTextArea;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.MockAuthorizationStrategy;
import org.jvnet.hudson.test.TestExtension;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

@WithJenkins
class PrincipalsViewAudienceTest {

    private static final String SEARCH =
            "descriptorByName/io.jenkins.plugins.authcommons.PrincipalsViewAudience/searchPrincipals?q=alpha";

    private static final String CHECK =
            "descriptorByName/io.jenkins.plugins.authcommons.PrincipalsViewAudience/checkPrincipals?value=bob";

    private JenkinsRule j;

    @BeforeEach
    void setUp(JenkinsRule rule) throws Exception {
        j = rule;
        JenkinsRule.DummySecurityRealm realm = j.createDummySecurityRealm();
        realm.addGroups("alice", "Team A, leads");
        j.jenkins.setSecurityRealm(realm);
        j.jenkins.setAuthorizationStrategy(new MockAuthorizationStrategy()
                .grant(Jenkins.READ, Item.READ, View.READ)
                .everywhere()
                .to("alice", "bob")
                .grant(View.CONFIGURE)
                .everywhere()
                .to("alice"));
        User.getById("bob", true);
        User.getById("alice", true)
                .addProperty(new UserExperimentalFlagsProperty(Map.of("new-dashboard-page.flag", "true")));
        j.jenkins.addView(new ListView("ops"));
    }

    @Test
    void includesUsersAndMembersOfGroups() {
        assertThat(includes(List.of(user("alice")), "alice"), is(true));
        assertThat(includes(List.of(user("Alice")), "alice"), is(true));
        assertThat(includes(List.of(user("alice")), "bob"), is(false));
        assertThat(includes(List.of(user("bob"), group("team a, leads")), "alice"), is(true));
        assertThat(includes(List.of(group("Team A, leads")), "bob"), is(false));
        assertThat(includes(List.of(group("authenticated")), "bob"), is(true));
        // A user is not a group of the same name
        assertThat(includes(List.of(group("alice")), "alice"), is(false));
        assertThat(includes(List.of(), "alice"), is(false));
        assertThat(new PrincipalsViewAudience(List.of(group("authenticated"))).includes(Jenkins.ANONYMOUS2), is(false));
    }

    private static boolean includes(List<PrincipalsViewAudience.Entry> entries, String user) {
        return new PrincipalsViewAudience(entries)
                .includes(User.getById(user, false).impersonate2());
    }

    @Test
    void entryIsEitherAUserOrAGroup() {
        PrincipalsViewAudience.Entry entry = new PrincipalsViewAudience.Entry();
        entry.setUser(" alice ");
        assertThat(entry.getUser(), is("alice"));
        assertThat(entry.getGroup(), nullValue());
        assertThat(entry, is(user("alice")));
        assertThat(entry.hashCode(), is(user("alice").hashCode()));
        assertThat(entry, not(group("alice")));
        assertThrows(IllegalArgumentException.class, () -> entry.setGroup("devs"));
        assertThrows(IllegalArgumentException.class, () -> new PrincipalsViewAudience.Entry().setGroup(" "));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PrincipalsViewAudience(List.of(new PrincipalsViewAudience.Entry())));
    }

    @Test
    void configuredOnAView() throws Exception {
        try (JenkinsRule.WebClient wc = j.createWebClient().login("alice")) {
            HtmlForm form = wc.goTo("view/ops/configure").getFormByName("viewConfig");
            form.getInputByName("jenkins-model-dashboard-PinnedByDefaultViewProperty")
                    .click();
            wc.waitForBackgroundJavaScript(10_000);
            HtmlSelect select = form.querySelector("select.dropdownList");
            select.setSelectedAttribute(select.getOptionByText("Users and groups"), true);
            wc.waitForBackgroundJavaScript(10_000);
            // HtmlUnit does not support custom elements, so the textarea is what the user gets
            ((HtmlTextArea) form.querySelector("textarea[name='_.principals']"))
                    .setText("USER:alice\nGROUP:Team A, leads");
            j.submit(form);
            List<PrincipalsViewAudience.Entry> expected = List.of(user("alice"), group("Team A, leads"));
            assertThat(entries(), is(expected));

            // Kept when saved again
            form = wc.goTo("view/ops/configure").getFormByName("viewConfig");
            wc.waitForBackgroundJavaScript(10_000);
            j.submit(form);
            assertThat(entries(), is(expected));

            // A line that is neither a user nor a group is not saved
            HtmlForm invalid = wc.goTo("view/ops/configure").getFormByName("viewConfig");
            wc.waitForBackgroundJavaScript(10_000);
            ((HtmlTextArea) invalid.querySelector("textarea[name='_.principals']")).setText("USER:alice\nbob");
            assertThrows(FailingHttpStatusCodeException.class, () -> j.submit(invalid));
            assertThat(entries(), is(expected));
        }
    }

    private List<PrincipalsViewAudience.Entry> entries() {
        return ((PrincipalsViewAudience) j.jenkins
                        .getView("ops")
                        .getProperties()
                        .get(PinnedByDefaultViewProperty.class)
                        .getAudience())
                .getEntries();
    }

    @Test
    void chosenPrincipalsHaveTheirNames() {
        JSONArray principals = JSONArray.fromObject(
                new PrincipalsViewAudience(List.of(group("alpha"), user("unknown"))).getPrincipalsJson());
        assertThat(principals.getJSONObject(0).getString("displayName"), is("Alpha Team"));
        assertThat(principals.getJSONObject(1).getString("displayName"), is("unknown"));
        assertThat(principals.getJSONObject(1).getString("type"), is("USER"));
    }

    @Test
    void onlyThoseWhoCanConfigureTheViewCanSearch() throws Exception {
        try (JenkinsRule.WebClient wc = j.createWebClient().login("alice")) {
            assertThat(
                    wc.goTo("view/ops/" + SEARCH, "application/json")
                            .getWebResponse()
                            .getContentAsString(),
                    containsString("Alpha Team"));
            wc.assertFails(SEARCH, 403);
        }
        try (JenkinsRule.WebClient wc = j.createWebClient().login("bob")) {
            wc.assertFails("view/ops/" + SEARCH, 403);
        }
    }

    @Test
    void configuringOwnViewsIsNotEnoughToSearch() throws Exception {
        try (JenkinsRule.WebClient wc = j.createWebClient().login("bob")) {
            wc.assertFails("me/my-views/view/all/" + SEARCH, 403);
            assertThat(postStatus(wc, "me/my-views/view/all/" + CHECK), is(403));
        }
        try (JenkinsRule.WebClient wc = j.createWebClient().login("alice")) {
            wc.assertFails("me/my-views/view/all/" + SEARCH, 403);
            assertThat(
                    wc.goTo("view/ops/" + SEARCH, "application/json")
                            .getWebResponse()
                            .getStatusCode(),
                    is(200));
            assertThat(postStatus(wc, "view/ops/" + CHECK), is(200));
        }
    }

    private int postStatus(JenkinsRule.WebClient wc, String path) throws Exception {
        WebRequest request = new WebRequest(new URL(j.getURL(), path), HttpMethod.POST);
        wc.addCrumb(request);
        wc.setThrowExceptionOnFailingStatusCode(false);
        return wc.getPage(request).getWebResponse().getStatusCode();
    }

    @Test
    void validatesPrincipals() {
        j.jenkins.setAuthorizationStrategy(hudson.security.AuthorizationStrategy.UNSECURED);
        PrincipalsViewAudience.DescriptorImpl descriptor =
                j.jenkins.getDescriptorByType(PrincipalsViewAudience.DescriptorImpl.class);
        FormValidation nobody = descriptor.doCheckPrincipals(null, " \n");
        assertThat(nobody.kind, is(FormValidation.Kind.WARNING));
        assertThat(nobody.getMessage(), containsString("Nobody is chosen"));
        assertThat(descriptor.doCheckPrincipals(null, null).kind, is(FormValidation.Kind.WARNING));
        assertThat(descriptor.doCheckPrincipals(null, "alice").kind, is(FormValidation.Kind.ERROR));
        assertThat(descriptor.doCheckPrincipals(null, "USER:alice\nGROUP:ops").kind, is(FormValidation.Kind.OK));
    }

    @TestExtension
    public static class TestProvider extends PrincipalSearchProvider {
        private static final Principal ALPHA = Principal.group("alpha", "Alpha Team", null);

        @Override
        public boolean isApplicable(@NonNull SecurityRealm realm) {
            return true;
        }

        @NonNull
        @Override
        public List<Principal> search(@NonNull String query, @NonNull Set<PrincipalType> types, int limit) {
            return ALPHA.sid().startsWith(query) ? List.of(ALPHA) : List.of();
        }

        @Override
        public Principal lookup(@NonNull String sid, @NonNull PrincipalType type) {
            return type == ALPHA.type() && sid.equals(ALPHA.sid()) ? ALPHA : null;
        }
    }
}
