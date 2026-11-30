package edu.lab.booking;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class AssetController {
    private final AssetService assets;
    public AssetController(AssetService assets) { this.assets = assets; }

    @GetMapping("/assets")
    public List<AssetService.Asset> all() { return assets.list(); }

    @GetMapping("/assets/{id}")
    public AssetService.Asset one(@PathVariable long id) { return assets.get(id); }

    @PutMapping("/admin/assets/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@PathVariable long id, @RequestBody AssetService.AssetInput input) {
        assets.save(id, input);
    }
}
