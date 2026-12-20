package com.lucabrasi.backend.inventory;
import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/products/{productId}/inventory")
public class AdminInventoryController {
    private final InventoryService inventory;
    public AdminInventoryController(InventoryService inventory) {this.inventory=inventory;}
    @PostMapping("/count")
    public String count(@PathVariable Long productId,@RequestParam(required=false) Long variantId,
            @RequestParam String sku,@RequestParam String size,@RequestParam String colour,@RequestParam int onHand,
            @RequestParam(defaultValue="false") boolean active,@RequestParam(defaultValue="0") long version,
            @RequestParam String reason,Principal principal,RedirectAttributes flash) {
        try {inventory.count(productId,variantId,sku,size,colour,onHand,active,version,principal.getName(),reason);flash.addFlashAttribute("success","Variant count recorded.");}
        catch(IllegalArgumentException ex) {flash.addFlashAttribute("error",ex.getMessage());}
        return "redirect:/admin/products/"+productId+"/edit#inventory";
    }
}
