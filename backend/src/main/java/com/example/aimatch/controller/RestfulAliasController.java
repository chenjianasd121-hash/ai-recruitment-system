package com.example.aimatch.controller;

import com.example.aimatch.common.ApiResponse;
import com.example.aimatch.common.PageData;
import com.example.aimatch.service.ApplicationService;
import com.example.aimatch.service.AuthService;
import com.example.aimatch.service.DocumentService;
import com.example.aimatch.service.EnterpriseService;
import com.example.aimatch.service.GraphService;
import com.example.aimatch.service.JobService;
import com.example.aimatch.service.MatchService;
import com.example.aimatch.service.ResumeService;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class RestfulAliasController {
    private final DocumentService documents;
    private final ResumeService resumes;
    private final EnterpriseService enterprises;
    private final JobService jobs;
    private final MatchService matches;
    private final ApplicationService applications;
    private final GraphService graphs;

    public RestfulAliasController(DocumentService documents, ResumeService resumes, EnterpriseService enterprises,
                                  JobService jobs, MatchService matches, ApplicationService applications, GraphService graphs) {
        this.documents = documents;
        this.resumes = resumes;
        this.enterprises = enterprises;
        this.jobs = jobs;
        this.matches = matches;
        this.applications = applications;
        this.graphs = graphs;
    }

    @GetMapping("/users/me/documents")
    public ApiResponse<PageData<Map<String, Object>>> myDocuments(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                  @RequestParam(defaultValue = "1") int pageNum,
                                                                  @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(documents.myDocuments(auth, pageNum, pageSize));
    }

    @GetMapping("/users/me/resume")
    public ApiResponse<Map<String, Object>> myResume(@RequestHeader(value = "Authorization", required = false) String auth) throws IOException {
        return ApiResponse.ok(resumes.defaultResume(auth));
    }

    @PutMapping("/users/me/resume")
    public ApiResponse<Boolean> updateMyResume(@RequestHeader(value = "Authorization", required = false) String auth,
                                               @RequestBody Map<String, Object> body) throws IOException {
        return ApiResponse.message("保存成功", resumes.updateMyResume(auth, body));
    }

    @GetMapping("/users/me/resumes")
    public ApiResponse<List<Map<String, Object>>> myResumes(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(resumes.myResumes(auth));
    }

    @PostMapping("/users/me/resumes/{resumeId}/default")
    public ApiResponse<Boolean> setDefaultResume(@RequestHeader(value = "Authorization", required = false) String auth,
                                                 @PathVariable Long resumeId) throws IOException {
        return ApiResponse.message("设置成功", resumes.setDefaultResume(auth, resumeId));
    }

    @GetMapping("/users/me/enterprise")
    public ApiResponse<Map<String, Object>> myEnterprise(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(enterprises.myEnterprise(auth));
    }

    @PutMapping("/users/me/enterprise")
    public ApiResponse<Boolean> updateMyEnterprise(@RequestHeader(value = "Authorization", required = false) String auth,
                                                   @RequestBody Map<String, Object> body) {
        return ApiResponse.message("保存成功", enterprises.updateMyEnterprise(auth, body));
    }

    @GetMapping("/enterprises/me/jobs")
    public ApiResponse<PageData<Map<String, Object>>> myEnterpriseJobs(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                       @RequestParam(defaultValue = "1") int pageNum,
                                                                       @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(jobs.myJobs(auth, pageNum, pageSize));
    }

    @GetMapping("/company/jobs/my")
    public ApiResponse<PageData<Map<String, Object>>> myCompanyJobs(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                    @RequestParam(defaultValue = "1") int pageNum,
                                                                    @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(jobs.myJobs(auth, pageNum, pageSize));
    }

    @GetMapping("/company/jobs/recommendable")
    public ApiResponse<List<Map<String, Object>>> recommendableCompanyJobs(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(jobs.recommendableJobs(auth));
    }

    @GetMapping("/company/jobs/{jobId}")
    public ApiResponse<Map<String, Object>> companyJobDetail(@RequestHeader(value = "Authorization", required = false) String auth,
                                                             @PathVariable Long jobId) throws IOException {
        return ApiResponse.ok(jobs.companyJobDetail(auth, jobId));
    }

    @PostMapping("/company/jobs/{jobId}/active")
    public ApiResponse<Boolean> activeCompanyJob(@RequestHeader(value = "Authorization", required = false) String auth,
                                                 @PathVariable Long jobId) {
        return ApiResponse.message("启用成功", jobs.updateStatus(auth, jobId, "OPEN"));
    }

    @PostMapping("/company/jobs/{jobId}/inactive")
    public ApiResponse<Boolean> inactiveCompanyJob(@RequestHeader(value = "Authorization", required = false) String auth,
                                                   @PathVariable Long jobId) {
        return ApiResponse.message("停用成功", jobs.updateStatus(auth, jobId, "CLOSED"));
    }

    @DeleteMapping("/company/jobs/{jobId}")
    public ApiResponse<Boolean> deleteCompanyJob(@RequestHeader(value = "Authorization", required = false) String auth,
                                                 @PathVariable Long jobId) {
        return ApiResponse.message("删除成功", jobs.delete(auth, jobId));
    }

    @GetMapping("/enterprises/me/applications")
    public ApiResponse<PageData<Map<String, Object>>> myEnterpriseApplications(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                               @RequestParam(defaultValue = "1") int pageNum,
                                                                               @RequestParam(required = false) Integer page,
                                                                               @RequestParam(defaultValue = "10") int pageSize,
                                                                               @RequestParam(required = false) Integer size) {
        return ApiResponse.ok(applications.companyApplications(auth, resolvePage(pageNum, page), resolveSize(pageSize, size)));
    }

    @GetMapping("/recommendations/jobs")
    public ApiResponse<PageData<Map<String, Object>>> recommendedJobs(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                      @RequestParam(required = false) Long resumeId,
                                                                      @RequestParam(defaultValue = "") String city,
                                                                      @RequestParam(defaultValue = "0") int minScore,
                                                                      @RequestParam(required = false) Integer expectedSalaryK,
                                                                      @RequestParam(defaultValue = "1") int pageNum,
                                                                      @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(matches.recommendedJobs(auth, resumeId, city, minScore, expectedSalaryK, pageNum, pageSize));
    }

    @PostMapping("/recommend/jobs")
    public ApiResponse<Map<String, Object>> recommendJobs(@RequestHeader(value = "Authorization", required = false) String auth,
                                                          @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(matches.recommendJobs(auth, body));
    }

    @PostMapping("/recommend/jobs/tasks")
    public ApiResponse<Map<String, Object>> startRecommendJobsTask(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                   @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(matches.startRecommendJobsTask(auth, body));
    }

    @GetMapping("/recommend/jobs/tasks/{taskId}")
    public ApiResponse<Map<String, Object>> recommendJobsTask(@RequestHeader(value = "Authorization", required = false) String auth,
                                                              @PathVariable String taskId) {
        return ApiResponse.ok(matches.recommendJobsTask(auth, taskId));
    }

    @GetMapping("/resumes/{resumeId}/graph")
    public ApiResponse<Map<String, Object>> resumeGraph(@RequestHeader(value = "Authorization", required = false) String auth,
                                                        @PathVariable Long resumeId) throws IOException {
        return ApiResponse.ok(graphs.personGraph(auth, resumeId));
    }

    @GetMapping("/jobs/{jobId}/graph")
    public ApiResponse<Map<String, Object>> jobGraph(@RequestHeader(value = "Authorization", required = false) String auth,
                                                     @PathVariable Long jobId) throws IOException {
        return ApiResponse.ok(graphs.jobGraph(auth, jobId));
    }

    @GetMapping("/jobs/{jobId}/candidate-recommendations")
    public ApiResponse<PageData<Map<String, Object>>> recommendedCandidates(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                            @PathVariable Long jobId,
                                                                            @RequestParam(defaultValue = "0") int minScore,
                                                                            @RequestParam(required = false) Integer minWorkYears,
                                                                            @RequestParam(required = false) Integer maxWorkYears,
                                                                            @RequestParam(defaultValue = "1") int pageNum,
                                                                            @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(matches.recommendedCandidates(auth, jobId, minScore, minWorkYears, maxWorkYears, pageNum, pageSize));
    }

    @PostMapping("/recommend/candidates")
    public ApiResponse<Map<String, Object>> recommendCandidates(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(matches.recommendCandidates(auth, body));
    }

    @PostMapping("/recommend/candidates/tasks")
    public ApiResponse<Map<String, Object>> startRecommendCandidatesTask(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                         @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(matches.startRecommendCandidatesTask(auth, body));
    }

    @GetMapping("/recommend/candidates/tasks/{taskId}")
    public ApiResponse<Map<String, Object>> recommendCandidatesTask(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                    @PathVariable String taskId) {
        return ApiResponse.ok(matches.recommendCandidatesTask(auth, taskId));
    }

    @PostMapping("/recommend/inference/tasks/status")
    public ApiResponse<Map<String, Object>> recommendationInferenceTasksStatus(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(matches.inferenceTasksStatus(auth, body));
    }

    @GetMapping("/recommend/match-detail")
    public ApiResponse<Map<String, Object>> recommendMatchDetail(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                 @RequestParam Long resumeId,
                                                                 @RequestParam Long jobId) {
        return ApiResponse.ok(matches.detail(auth, resumeId, jobId));
    }

    @GetMapping("/matches")
    public ApiResponse<Map<String, Object>> matchDetail(@RequestHeader(value = "Authorization", required = false) String auth,
                                                        @RequestParam Long resumeId,
                                                        @RequestParam Long jobId) {
        return ApiResponse.ok(matches.detail(auth, resumeId, jobId));
    }

    @GetMapping("/users/me/applications")
    public ApiResponse<PageData<Map<String, Object>>> myApplications(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                     @RequestParam(defaultValue = "1") int pageNum,
                                                                     @RequestParam(required = false) Integer page,
                                                                     @RequestParam(defaultValue = "10") int pageSize,
                                                                     @RequestParam(required = false) Integer size) {
        return ApiResponse.ok(applications.myApplications(auth, resolvePage(pageNum, page), resolveSize(pageSize, size)));
    }

    @GetMapping("/users/me/applications/summary")
    public ApiResponse<Map<String, Object>> myApplicationSummary(@RequestHeader(value = "Authorization", required = false) String auth) {
        return ApiResponse.ok(applications.myApplicationSummary(auth));
    }

    @PatchMapping("/users/me/applications/{applicationId}/withdraw")
    public ApiResponse<Map<String, Object>> withdrawMyApplication(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                  @PathVariable Long applicationId) {
        return ApiResponse.message("撤销成功", applications.withdraw(auth, applicationId));
    }

    @PostMapping("/jobs/{jobId}/applications")
    public ApiResponse<Map<String, Object>> createApplication(@RequestHeader(value = "Authorization", required = false) String auth,
                                                              @PathVariable Long jobId,
                                                              @RequestBody Map<String, Object> body) {
        return ApiResponse.message("投递成功", applications.createForJob(auth, jobId, body));
    }

    @GetMapping("/jobs/{jobId}/applications")
    public ApiResponse<PageData<Map<String, Object>>> jobApplications(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                      @PathVariable Long jobId,
                                                                      @RequestParam(defaultValue = "1") int pageNum,
                                                                      @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(applications.jobApplications(auth, jobId, pageNum, pageSize));
    }

    private static int resolvePage(int pageNum, Integer page) {
        return page == null ? pageNum : page;
    }

    private static int resolveSize(int pageSize, Integer size) {
        return size == null ? pageSize : size;
    }
}
