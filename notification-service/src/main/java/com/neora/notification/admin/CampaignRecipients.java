package com.neora.notification.admin;

import com.neora.shared.error.ConflictException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import java.util.*;

/** Resolve only registered, enabled customers through the authorized directory. */
@Component
public class CampaignRecipients {
    private final RestClient auth;
    public CampaignRecipients(@Value("${AUTH_URL:http://localhost:8081}") String url){var factory=new org.springframework.http.client.JdkClientHttpRequestFactory(java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(3)).build());factory.setReadTimeout(java.time.Duration.ofSeconds(10));auth=RestClient.builder().requestFactory(factory).baseUrl(url).build();}
    public record Directory(List<Map<String,Object>> content,int totalPages){}
    public List<String> resolve(String bearer,List<String> selected,boolean all){
        var ids=new LinkedHashSet<String>();
        if(all){
            for(int page=0;page<50;page++){
                var result=auth.get().uri("/api/v1/admin/customers?page="+page+"&size=100").header("Authorization",bearer).retrieve().body(Directory.class);
                if(result==null)throw new ConflictException("Không đọc được danh sách khách hàng");
                if(result.totalPages()>50)throw new ConflictException("Mỗi chiến dịch hỗ trợ tối đa 5000 tài khoản; hãy chọn nhóm cụ thể");
                result.content().stream().filter(row->Boolean.TRUE.equals(row.get("enabled"))).map(row->(String)row.get("id")).forEach(ids::add);
                if(page+1>=result.totalPages())break;
            }
        }else{
            if(selected.isEmpty())throw new ConflictException("Chọn ít nhất một khách hàng");
            var verified=auth.post().uri("/api/v1/admin/customers/recipients").header("Authorization",bearer).body(Map.of("customerIds",selected)).retrieve().body(String[].class);
            if(verified==null)throw new ConflictException("Không đọc được nhóm khách hàng");ids.addAll(Arrays.asList(verified));
        }
        if(ids.isEmpty())throw new ConflictException("Không có khách hàng đang hoạt động để gửi");
        return List.copyOf(ids);
    }
}
